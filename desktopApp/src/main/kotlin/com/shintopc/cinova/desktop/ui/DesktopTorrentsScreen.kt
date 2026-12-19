package com.shintopc.cinova.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.sources.torrent.TorrentResultItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.net.URI

@Composable
fun DesktopTorrentsScreen(state: DesktopAppState) {
    val torrentEnabled = state.ecosystemAccess.isEnabled(com.shintopc.cinova.desktop.state.EcosystemId.TORRENT)
    val engine = state.torrentEngine
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<TorrentResultItem>>(emptyList()) }
    var errors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var sortBySeeders by remember { mutableStateOf(true) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!torrentEnabled) {
            Text(
                text = "Torrent Providers are disabled. Enable them in Settings → Developer Options → Ecosystem & Extension Control.",
                color = CinovaColors.OrangeSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search torrents (YTS, TorrentsCSV, Nyaa)…") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CinovaColors.OrangePrimary,
                    unfocusedBorderColor = CinovaColors.GlassBorder,
                    focusedTextColor = CinovaColors.TextPrimary,
                    unfocusedTextColor = CinovaColors.TextPrimary,
                ),
            )
            Button(
                onClick = {
                    searchJob?.cancel()
                    val q = query.trim()
                    if (q.isEmpty()) return@Button
                    searchJob = scope.launch {
                        searching = true
                        statusMsg = null
                        val batch = engine.search(q)
                        results = batch.items
                        errors = batch.errors
                        statusMsg = "Found ${batch.items.size} torrent(s)."
                        searching = false
                    }
                },
                enabled = torrentEnabled && query.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CinovaColors.OrangePrimary,
                    contentColor = Color(0xFF0C0D10),
                ),
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Search", fontWeight = FontWeight.Bold)
            }
        }

        // Sort & provider enable/disable chips
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item("sort_seeders") {
                FilterChip(
                    selected = sortBySeeders,
                    onClick = { sortBySeeders = true },
                    label = { Text("Sort: Seeders") },
                )
            }
            item("sort_title") {
                FilterChip(
                    selected = !sortBySeeders,
                    onClick = { sortBySeeders = false },
                    label = { Text("Sort: Title") },
                )
            }
            items(engine.allProviders(), key = { it.id }) { p ->
                var enabled by remember(p.id) { mutableStateOf(engine.isEnabled(p.id)) }
                FilterChip(
                    selected = enabled,
                    onClick = {
                        enabled = !enabled
                        engine.setEnabled(p.id, enabled)
                    },
                    label = { Text(p.name) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CinovaColors.OrangePrimary.copy(alpha = 0.22f),
                        selectedLabelColor = CinovaColors.OrangeSecondary,
                        labelColor = CinovaColors.TextTertiary,
                    ),
                )
            }
        }

        if (searching) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CinovaColors.OrangePrimary)
        }
        statusMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = CinovaColors.OrangeSecondary) }
        if (errors.isNotEmpty()) {
            Text(
                text = "Provider errors: " + errors.entries.joinToString(" · ") { "${it.key}: ${it.value}" },
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFFF6B6B),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        val displayed = if (sortBySeeders) results.sortedByDescending { it.seeders } else results.sortedBy { it.title.lowercase() }
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(displayed, key = { "${it.providerId}:${it.infoHash}:${it.title}" }) { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CinovaColors.Surface)
                        .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(item.title, color = CinovaColors.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(
                                item.providerName,
                                item.sizeLabel.takeIf { it.isNotBlank() },
                                "S: ${item.seeders}",
                                "L: ${item.leechers}",
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = CinovaColors.TextSecondary,
                        )
                    }
                    IconButton(
                        onClick = {
                            runCatching {
                                Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(item.magnetUri), null)
                                statusMsg = "Copied magnet link for ${item.title}."
                            }
                        },
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy magnet", tint = CinovaColors.TextSecondary)
                    }
                    IconButton(
                        onClick = {
                            if (item.isValidMagnet && Desktop.isDesktopSupported()) {
                                runCatching { Desktop.getDesktop().browse(URI(item.magnetUri)) }
                                    .onFailure { statusMsg = "No system magnet handler registered." }
                            }
                        },
                    ) {
                        Icon(Icons.Default.OpenInBrowser, contentDescription = "Open magnet", tint = CinovaColors.OrangeSecondary)
                    }
                }
            }
        }
    }
}
