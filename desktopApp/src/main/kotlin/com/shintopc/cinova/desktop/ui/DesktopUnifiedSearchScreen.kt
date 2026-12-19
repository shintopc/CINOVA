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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.sources.model.CinovaMedia
import com.shintopc.cinova.sources.model.CinovaSearchQuery
import com.shintopc.cinova.sources.model.CinovaSourceError
import com.shintopc.cinova.sources.model.CinovaStream
import com.shintopc.cinova.sources.model.OrchestratedSearchEvent
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun DesktopUnifiedSearchScreen(state: DesktopAppState) {
    val scope = rememberCoroutineScope()
    var liveResults by remember { mutableStateOf<List<CinovaMedia>>(emptyList()) }
    var liveErrors by remember { mutableStateOf<List<CinovaSourceError>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var selectedMedia by remember { mutableStateOf<CinovaMedia?>(null) }
    var streams by remember { mutableStateOf<List<CinovaStream>>(emptyList()) }
    var loadingStreams by remember { mutableStateOf(false) }
    var streamMessage by remember { mutableStateOf<String?>(null) }

    val activeSources = state.orchestrator.activeSources().count { it.capabilities.supportsSearch }
    val q = state.searchQuery.trim()

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = state::updateSearch,
                placeholder = { Text("Search movies, series across enabled sources…", color = CinovaColors.TextTertiary) },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = CinovaColors.OrangeSecondary) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CinovaColors.OrangePrimary,
                    unfocusedBorderColor = CinovaColors.GlassBorder,
                    focusedTextColor = CinovaColors.TextPrimary,
                    unfocusedTextColor = CinovaColors.TextPrimary,
                ),
                modifier = Modifier.weight(1f),
            )
            GlassButton(
                onClick = {
                    searchJob?.cancel()
                    if (q.isEmpty()) return@GlassButton
                    liveResults = emptyList()
                    liveErrors = emptyList()
                    searchJob = scope.launch {
                        searching = true
                        val incremental = mutableListOf<CinovaMedia>()
                        state.orchestrator.search(CinovaSearchQuery(q)).collect { event ->
                            when (event) {
                                is OrchestratedSearchEvent.PartialResult -> {
                                    incremental += event.result.items
                                    liveResults = state.orchestrator.deduplicateAndRank(incremental, q)
                                    event.result.error?.let { liveErrors = liveErrors + it }
                                }
                                is OrchestratedSearchEvent.Completed -> {
                                    liveResults = event.aggregated
                                    liveErrors = event.errors
                                }
                            }
                        }
                        searching = false
                    }
                },
                primary = true,
                enabled = q.isNotEmpty(),
            ) {
                Text("Search", color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold)
            }
        }

        if (searching) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CinovaColors.OrangePrimary)
        }

        if (liveErrors.isNotEmpty()) {
            Text(
                text = "Source errors: " + liveErrors.joinToString(" · ") { "${it.ecosystem.label}: ${it.message}" },
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFFF6B6B),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (activeSources == 0) {
            GlassPanel(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "No search-capable sources registered yet. Add a Stremio addon (Ctrl+9) or enable a JS ecosystem plugin to search live sources.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CinovaColors.TextSecondary,
                )
            }
        } else {
            Text(
                text = "$activeSources active search source(s) · ${liveResults.size} result(s)",
                style = MaterialTheme.typography.bodySmall,
                color = CinovaColors.TextSecondary,
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(liveResults, key = { "${it.sourceId}:${it.id}:${it.metadata.title}" }) { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CinovaColors.Surface)
                        .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(12.dp))
                        .clickable {
                            selectedMedia = item
                            streams = emptyList()
                            streamMessage = null
                            loadingStreams = true
                            scope.launch {
                                val (found, errs) = state.orchestrator.collectStreams(item.id, item.type)
                                streams = found
                                if (found.isEmpty()) {
                                    streamMessage = if (errs.isNotEmpty()) {
                                        "Errors: " + errs.joinToString(" · ") { it.message }
                                    } else {
                                        "No playable streams returned by active sources."
                                    }
                                }
                                loadingStreams = false
                            }
                        }
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(item.metadata.title, color = CinovaColors.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(
                                item.ecosystem.label,
                                item.type.name,
                                item.metadata.year?.toString(),
                                if (item.alternateSources.size > 1) "${item.alternateSources.size} sources" else null,
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = CinovaColors.TextSecondary,
                        )
                    }
                    Text("View Streams", style = MaterialTheme.typography.labelMedium, color = CinovaColors.OrangeSecondary)
                }
            }
        }
    }

    selectedMedia?.let { media ->
        AlertDialog(
            onDismissRequest = { selectedMedia = null },
            containerColor = CinovaColors.SurfaceElevated,
            title = {
                Text(
                    text = media.metadata.title + (media.metadata.year?.let { " ($it)" } ?: ""),
                    color = CinovaColors.TextPrimary,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (media.metadata.description.isNotBlank()) {
                        Text(
                            text = media.metadata.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = CinovaColors.TextSecondary,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (loadingStreams) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = CinovaColors.OrangePrimary)
                            Text("Fetching streams from active sources…", color = CinovaColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                    } else if (streams.isEmpty()) {
                        Text(
                            text = streamMessage ?: "No streams found.",
                            style = MaterialTheme.typography.bodySmall,
                            color = CinovaColors.TextSecondary,
                        )
                    } else {
                        streams.forEach { s ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CinovaColors.Surface)
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(s.sourceName, color = CinovaColors.TextPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        listOfNotNull(s.ecosystem.label, s.quality, s.format.takeIf { it.isNotBlank() }).joinToString(" · "),
                                        color = CinovaColors.TextSecondary,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                GlassButton(
                                    onClick = {
                                        scope.launch {
                                            val err = state.resolveAndPlayStream(s, media.metadata.title)
                                            if (err != null) streamMessage = err
                                            else selectedMedia = null
                                        }
                                    },
                                    primary = true,
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color(0xFF0C0D10), modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Play", color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedMedia = null }) { Text("Close") }
            },
        )
    }
}
