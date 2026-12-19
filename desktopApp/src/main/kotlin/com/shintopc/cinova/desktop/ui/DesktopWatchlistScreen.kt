package com.shintopc.cinova.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shintopc.cinova.desktop.components.GlassButton
import com.shintopc.cinova.desktop.components.GlassPanel
import com.shintopc.cinova.desktop.navigation.DesktopRoute
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.theme.CinovaColors

@Composable
fun DesktopWatchlistScreen(state: DesktopAppState) {
    val lib = state.library
    var tab by remember { mutableStateOf(0) } // 0 = Watchlist, 1 = Continue Watching
    var filter by remember { mutableStateOf<String?>(null) } // null = All, "Movie", "Series"

    LaunchedEffect(lib) { lib.refresh() }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = tab == 0,
                onClick = { tab = 0 },
                label = { Text("My Watchlist (${lib.watchlist.size})") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = CinovaColors.OrangePrimary.copy(alpha = 0.22f),
                    selectedLabelColor = CinovaColors.OrangeSecondary,
                    labelColor = CinovaColors.TextSecondary,
                ),
            )
            FilterChip(
                selected = tab == 1,
                onClick = { tab = 1 },
                label = { Text("Continue Watching (${lib.continueWatching.size})") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = CinovaColors.OrangePrimary.copy(alpha = 0.22f),
                    selectedLabelColor = CinovaColors.OrangeSecondary,
                    labelColor = CinovaColors.TextSecondary,
                ),
            )
        }

        lib.statusMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = CinovaColors.OrangeSecondary) }

        if (tab == 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(null to "All", "Movie" to "Movies", "Series" to "Series").forEach { (value, label) ->
                    FilterChip(
                        selected = filter == value,
                        onClick = { filter = value },
                        label = { Text(label) },
                    )
                }
            }
            val items = lib.filteredWatchlist(filter)
            if (items.isEmpty()) {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Text(
                        text = "Your Watchlist is empty. Save movies or series from Home or Discovery to find them here.",
                        color = CinovaColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                    items(items, key = { it.key }) { b ->
                        val card = with(lib) { b.toDesktopCard() }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(CinovaColors.Surface)
                                .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(10.dp))
                                .clickable { state.openDetails(card) }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(b.name, color = CinovaColors.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${b.type ?: "Title"} · ${b.api.uppercase()}",
                                    color = CinovaColors.TextSecondary,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            GlassButton(
                                onClick = {
                                    state.updateSearch(b.name)
                                    state.navigate(DesktopRoute.SEARCH)
                                },
                                primary = true,
                            ) {
                                Icon(Icons.Default.PlayArrow, null, tint = Color(0xFF0C0D10), modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Find Streams", color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold)
                            }
                            IconButton(onClick = { lib.removeFromWatchlist(b.api, b.url) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove from Watchlist", tint = CinovaColors.TextSecondary)
                            }
                        }
                    }
                }
            }
        } else {
            val entries = lib.continueWatching
            if (entries.isEmpty()) {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Text(
                        text = "No playback history yet. Start watching a movie or series to resume it here.",
                        color = CinovaColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                    items(entries, key = { it.key }) { e ->
                        val frac = if (e.durationMs > 0L) (e.positionMs.toFloat() / e.durationMs.toFloat()).coerceIn(0f, 1f) else 0f
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(CinovaColors.Surface)
                                .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(e.name, color = CinovaColors.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val timeLabel = formatMs(e.positionMs) + if (e.durationMs > 0L) " / ${formatMs(e.durationMs)}" else ""
                                    Text(
                                        listOfNotNull(e.episodeLabel, timeLabel).joinToString(" · "),
                                        color = CinovaColors.TextSecondary,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                GlassButton(
                                    onClick = {
                                        val card = with(lib) { e.toDesktopCard() }
                                        if (e.url.startsWith("tmdb:")) {
                                            state.openDetails(card)
                                        } else {
                                            state.updateSearch(e.name)
                                            state.navigate(DesktopRoute.SEARCH)
                                        }
                                    },
                                    primary = true,
                                ) {
                                    Text("Resume", color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold)
                                }
                                IconButton(onClick = { lib.removeHistoryEntry(e.api, e.url) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remove", tint = CinovaColors.TextSecondary)
                                }
                            }
                            if (e.durationMs > 0L) {
                                LinearProgressIndicator(
                                    progress = { frac },
                                    modifier = Modifier.fillMaxWidth().height(3.dp),
                                    color = CinovaColors.OrangePrimary,
                                    trackColor = CinovaColors.SurfaceElevated,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
