package com.shintopc.cinova.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shintopc.cinova.desktop.components.GlassButton
import com.shintopc.cinova.desktop.components.GlassPanel
import com.shintopc.cinova.desktop.navigation.DesktopRoute
import com.shintopc.cinova.desktop.player.PlaybackRequest
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.state.PlaybackMetadata
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.downloads.DownloadMediaType
import com.shintopc.cinova.downloads.DownloadStatus
import com.shintopc.cinova.downloads.DownloadTask
import java.io.File

@Composable
fun DesktopDownloadsScreen(state: DesktopAppState) {
    val manager = state.downloads
    if (manager == null) {
        GlassPanel(Modifier.fillMaxWidth()) {
            Text(
                text = "Download Manager storage is not initialized.",
                color = CinovaColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        return
    }

    val tasks by manager.tasks.collectAsState()
    var tab by remember { mutableStateOf(0) } // 0 = Queue, 1 = Offline Library
    var search by remember { mutableStateOf("") }
    var mediaFilter by remember { mutableStateOf<DownloadMediaType?>(null) }

    val diag = remember(tasks) { manager.diagnostics() }
    val completed = tasks.filter { it.status == DownloadStatus.COMPLETED }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = tab == 0,
                onClick = { tab = 0 },
                label = { Text("Queue (${tasks.size})") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = CinovaColors.OrangePrimary.copy(alpha = 0.22f),
                    selectedLabelColor = CinovaColors.OrangeSecondary,
                    labelColor = CinovaColors.TextSecondary,
                ),
            )
            FilterChip(
                selected = tab == 1,
                onClick = { tab = 1 },
                label = { Text("Offline Library (${completed.size})") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = CinovaColors.OrangePrimary.copy(alpha = 0.22f),
                    selectedLabelColor = CinovaColors.OrangeSecondary,
                    labelColor = CinovaColors.TextSecondary,
                ),
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (diag.freeBytes >= 0L) "Free: ${formatSize(diag.freeBytes)}" else "",
                color = CinovaColors.TextTertiary,
                style = MaterialTheme.typography.bodySmall,
            )
            FilterChip(
                selected = false,
                onClick = manager::rescanOfflineLibrary,
                label = { Text("Rescan") },
            )
        }

        if (tab == 0) {
            if (tasks.isEmpty()) {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Text(
                        text = "Download queue is empty. Authorized direct HTTP/HTTPS media downloads appear here with pause, resume, and retry controls.",
                        color = CinovaColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(tasks, key = { it.id }) { t ->
                        DownloadTaskRow(
                            task = t,
                            onPause = { manager.pause(t.id) },
                            onResume = { manager.resume(t.id) },
                            onCancel = { manager.cancel(t.id) },
                            onRemove = { manager.removeTask(t.id, deleteFile = false) },
                            onPlay = { playOfflineTask(state, t) },
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search offline movies & episodes…", color = CinovaColors.TextTertiary) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CinovaColors.OrangePrimary,
                        unfocusedBorderColor = CinovaColors.GlassBorder,
                        focusedTextColor = CinovaColors.TextPrimary,
                        unfocusedTextColor = CinovaColors.TextPrimary,
                    ),
                    modifier = Modifier.weight(1f),
                )
                listOf(null to "All", DownloadMediaType.MOVIE to "Movies", DownloadMediaType.EPISODE to "Episodes").forEach { (type, label) ->
                    FilterChip(
                        selected = mediaFilter == type,
                        onClick = { mediaFilter = type },
                        label = { Text(label) },
                    )
                }
            }

            val filtered = completed.filter { t ->
                val matchesType = when (mediaFilter) {
                    null -> true
                    DownloadMediaType.EPISODE -> t.mediaType == DownloadMediaType.EPISODE || t.mediaType == DownloadMediaType.SERIES
                    else -> t.mediaType == mediaFilter
                }
                val q = search.trim()
                val matchesQuery = q.isEmpty() || t.title.contains(q, ignoreCase = true) || t.episodeTitle.orEmpty().contains(q, ignoreCase = true)
                matchesType && matchesQuery
            }.sortedByDescending { it.updatedAtMs }

            if (filtered.isEmpty()) {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Text(
                        text = "No completed offline media found in CINOVA's managed download folder.",
                        color = CinovaColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(filtered, key = { it.id }) { t ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(CinovaColors.Surface)
                                .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(12.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = listOfNotNull(t.title, t.episodeLabel).joinToString(" · "),
                                    color = CinovaColors.TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val detail = listOfNotNull(
                                    t.mediaType.name,
                                    if (t.totalBytes > 0L) formatSize(t.totalBytes) else null,
                                    if (t.fileMissing) "MISSING FILE" else "Offline Ready",
                                    if (t.subtitlePaths.isNotEmpty()) "${t.subtitlePaths.size} sub(s)" else null,
                                ).joinToString(" · ")
                                Text(
                                    text = detail,
                                    color = if (t.fileMissing) Color(0xFFFF6B6B) else CinovaColors.TextSecondary,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (!t.fileMissing) {
                                GlassButton(onClick = { playOfflineTask(state, t) }, primary = true) {
                                    Icon(Icons.Default.PlayArrow, null, tint = Color(0xFF0C0D10), modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Play", color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold)
                                }
                            }
                            IconButton(onClick = { manager.removeTask(t.id, deleteFile = true) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete download", tint = CinovaColors.TextSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadTaskRow(
    task: DownloadTask,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
    onPlay: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CinovaColors.Surface)
            .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = listOfNotNull(task.title, task.episodeLabel).joinToString(" · "),
                    color = CinovaColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sizeInfo = formatSize(task.downloadedBytes) +
                    if (task.totalBytes > 0L) " / ${formatSize(task.totalBytes)} (${task.progressPercent}%)" else ""
                val speedInfo = if (task.speedBytesPerSec > 0L) "${formatSize(task.speedBytesPerSec)}/s" else null
                Text(
                    text = listOfNotNull(task.status.name, sizeInfo, speedInfo).joinToString(" · "),
                    color = if (task.status == DownloadStatus.FAILED) Color(0xFFFF6B6B) else CinovaColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                task.error?.let { err ->
                    Text(err, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            when (task.status) {
                DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED, DownloadStatus.INITIALIZING -> {
                    IconButton(onClick = onPause) { Icon(Icons.Default.Pause, "Pause", tint = CinovaColors.TextPrimary) }
                    IconButton(onClick = onCancel) { Icon(Icons.Default.Close, "Cancel", tint = CinovaColors.TextSecondary) }
                }
                DownloadStatus.PAUSED -> {
                    IconButton(onClick = onResume) { Icon(Icons.Default.PlayArrow, "Resume", tint = CinovaColors.OrangeSecondary) }
                    IconButton(onClick = onCancel) { Icon(Icons.Default.Close, "Cancel", tint = CinovaColors.TextSecondary) }
                }
                DownloadStatus.FAILED, DownloadStatus.CANCELLED -> {
                    IconButton(onClick = onResume) { Icon(Icons.Default.Refresh, "Retry", tint = CinovaColors.OrangeSecondary) }
                    IconButton(onClick = onRemove) { Icon(Icons.Default.Delete, "Remove", tint = CinovaColors.TextSecondary) }
                }
                DownloadStatus.COMPLETED -> {
                    if (!task.fileMissing) {
                        GlassButton(onClick = onPlay, primary = true) {
                            Text("Play", color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold)
                        }
                    }
                    IconButton(onClick = onRemove) { Icon(Icons.Default.Delete, "Remove from queue", tint = CinovaColors.TextSecondary) }
                }
                DownloadStatus.VERIFYING -> Unit
            }
        }
        if (task.status in setOf(DownloadStatus.DOWNLOADING, DownloadStatus.PAUSED, DownloadStatus.INITIALIZING)) {
            LinearProgressIndicator(
                progress = { task.progressFraction },
                modifier = Modifier.fillMaxWidth().height(3.dp),
                color = CinovaColors.OrangePrimary,
                trackColor = CinovaColors.SurfaceElevated,
            )
        }
    }
}

private fun playOfflineTask(state: DesktopAppState, task: DownloadTask) {
    val file = File(task.destinationPath)
    if (!file.isFile) return
    val isEp = task.mediaType == DownloadMediaType.EPISODE || task.mediaType == DownloadMediaType.SERIES
    val api = if (task.stableMediaId?.startsWith("tmdb:") == true) "tmdb" else "offline"
    val epData = task.episodeData ?: task.destinationPath
    val resumeMs = state.library.resumePositionFor(api, epData)
    state.playback.open(
        request = PlaybackRequest(url = file.absolutePath),
        metadata = PlaybackMetadata(
            title = task.title,
            subtitle = listOfNotNull("Offline", task.episodeLabel, task.fileName).joinToString(" · "),
            logoUrl = task.posterUrl,
            isLive = false,
            contentType = if (isEp) "TvSeries" else "Movie",
            mediaApi = api,
            mediaId = task.stableMediaId ?: task.destinationPath,
            episodeData = epData,
            episodeLabel = task.episodeLabel,
            isEpisode = isEp,
            resumePositionMs = resumeMs,
        ),
    )
    task.subtitlePaths.firstOrNull { File(it).isFile }?.let { subPath ->
        state.playback.loadSubtitleFile(subPath)
    }
    state.navigate(DesktopRoute.PLAYER)
}

private fun formatSize(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) return "%.2f GB".format(gb)
    val mb = bytes / (1024.0 * 1024.0)
    if (mb >= 1.0) return "%.1f MB".format(mb)
    return "${bytes / 1024} KB"
}
