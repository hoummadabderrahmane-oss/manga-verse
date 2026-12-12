package com.mangaverse.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mangaverse.app.data.DownloadState
import com.mangaverse.app.data.DownloadTask
import com.mangaverse.app.data.SampleData
import com.mangaverse.app.ui.MangaVerseAppState
import com.mangaverse.app.ui.components.*
import com.mangaverse.app.ui.theme.MvColors

@Composable
fun DownloadsScreen(state: MangaVerseAppState, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("downloads-list"),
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
                    Text("Downloads", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onBackground)
                    Text(
                        state.downloads.count { it.state == DownloadState.Completed }.toString() +
                            " chapters on device · " + state.queuedCount + " in the queue",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                SampleBadge()
            }
        }

        item {
            PhaseNotice(
                text = "The queue below is sample data and its buttons only change what you see on this screen. " +
                    "Nothing is fetched, written to storage or sent over the network: this build has no internet " +
                    "permission at all. The real WorkManager queue arrives in phase 5.",
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Spacer(Modifier.height(16.dp))
        }

        item {
            StoragePanel(state)
            Spacer(Modifier.height(16.dp))
        }

        item {
            DownloadPreferences(state)
            Spacer(Modifier.height(22.dp))
        }

        item {
            SectionHeader(
                title = "Queue",
                subtitle = "Sample chapters",
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Spacer(Modifier.height(10.dp))
        }

        items(state.downloads.size) { index ->
            val task = state.downloads[index]
            DownloadRow(
                task = task,
                state = state,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 5.dp)
            )
        }

        item {
            Spacer(Modifier.height(20.dp))
            PhaseNotice(
                text = "Offline reading needs authorised content from a provider that permits download. " +
                    "Chapter files are not fetched from any provider yet, so no row in this list has a real " +
                    "file behind it.",
                modifier = Modifier.padding(horizontal = 20.dp),
                tone = MvColors.Warning
            )
        }
    }
}

@Composable
private fun StoragePanel(state: MangaVerseAppState) {
    val usedGb = state.usedStorageMb / 1024f
    val limit = state.storageLimitGb
    MvPanel(Modifier.padding(horizontal = 20.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Device storage",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    String.format("%.2f GB of %.0f GB", usedGb, limit),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(10.dp))
            ProgressLine(progress = if (limit > 0f) usedGb / limit else 0f, height = 8)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TagPill(state.downloads.count { it.state == DownloadState.Completed }.toString() + " chapters saved")
                TagPill(state.queuedCount.toString() + " pending", color = MvColors.RoseSoft)
            }
        }
    }
}

@Composable
private fun DownloadPreferences(state: MangaVerseAppState) {
    MvPanel(Modifier.padding(horizontal = 20.dp)) {
        Column {
            Text(
                "Download preferences",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Saved on this device. Nothing downloads until the queue engine arrives in phase 5.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            SettingSwitchRow(
                title = "Wi-Fi only",
                subtitle = "Never start a chapter download on mobile data",
                checked = state.wifiOnly,
                onCheckedChange = { state.wifiOnly = it }
            )
            SettingSwitchRow(
                title = "Automatic cleanup",
                subtitle = "Remove finished chapters once you have read them",
                checked = state.autoCleanup,
                onCheckedChange = { state.autoCleanup = it }
            )
            Spacer(Modifier.height(6.dp))
            SliderRow(
                title = "Simultaneous downloads",
                value = state.concurrentDownloads,
                valueLabel = state.concurrentDownloads.toInt().toString(),
                range = 1f..5f,
                steps = 3,
                onValueChange = { state.concurrentDownloads = it }
            )
            SliderRow(
                title = "Storage limit",
                value = state.storageLimitGb,
                valueLabel = state.storageLimitGb.toInt().toString() + " GB",
                range = 1f..16f,
                steps = 14,
                onValueChange = { state.storageLimitGb = it }
            )
        }
    }
}

@Composable
private fun SliderRow(
    title: String,
    value: Float,
    valueLabel: String,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit
) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                valueLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MvColors.Gold
            )
        }
        Slider(
            modifier = Modifier.padding(horizontal = 6.dp),
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = MvColors.Rose,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        )
    }
}

@Composable
private fun DownloadRow(
    task: DownloadTask,
    state: MangaVerseAppState,
    modifier: Modifier = Modifier
) {
    val title = state.title(task.titleId) ?: return
    val accent = when (task.state) {
        DownloadState.Completed -> MvColors.Success
        DownloadState.Failed -> MvColors.Danger
        DownloadState.Paused -> MvColors.Warning
        DownloadState.Downloading -> MvColors.Gold
        DownloadState.Queued -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val percent = (task.progress * 100).toInt()
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    title.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    "Chapter " + task.chapter + " · " + String.format("%.1f", task.sizeMb) + " MB",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f))
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(task.state.label, style = MaterialTheme.typography.labelSmall, color = accent)
            }
        }
        Spacer(Modifier.height(10.dp))
        ProgressLine(
            progress = task.progress,
            brush = Brush.horizontalGradient(listOf(accent, accent.copy(alpha = 0.5f)))
        )
        Spacer(Modifier.height(6.dp))
        Text(
            when (task.state) {
                DownloadState.Completed -> "Saved locally · sample"
                DownloadState.Failed -> task.note ?: "Download failed"
                DownloadState.Paused -> percent.toString() + "% · paused"
                DownloadState.Queued -> "Waiting for a free slot"
                DownloadState.Downloading -> percent.toString() + "% · sample progress"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (task.state) {
                DownloadState.Downloading -> {
                    MvActionChip("Pause") { state.pauseDownload(task.id) }
                    MvActionChip("Cancel", tone = MvColors.Danger) { state.cancelDownload(task.id) }
                }
                DownloadState.Paused -> {
                    MvActionChip("Resume") { state.resumeDownload(task.id) }
                    MvActionChip("Remove", tone = MvColors.Danger) { state.removeDownload(task.id) }
                }
                DownloadState.Queued -> {
                    MvActionChip("Start now") { state.resumeDownload(task.id) }
                    MvActionChip("Cancel", tone = MvColors.Danger) { state.cancelDownload(task.id) }
                }
                DownloadState.Failed -> {
                    MvActionChip("Retry") { state.retryDownload(task.id) }
                    MvActionChip("Remove", tone = MvColors.Danger) { state.removeDownload(task.id) }
                }
                DownloadState.Completed -> {
                    MvActionChip("Read") { state.openTitle(task.titleId) }
                    MvActionChip("Delete", tone = MvColors.Danger) { state.removeDownload(task.id) }
                }
            }
        }
    }
}
