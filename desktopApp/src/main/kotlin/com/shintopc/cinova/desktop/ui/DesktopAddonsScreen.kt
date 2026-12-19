package com.shintopc.cinova.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.shintopc.cinova.desktop.navigation.DesktopRoute
import com.shintopc.cinova.desktop.player.PlaybackRequest
import com.shintopc.cinova.desktop.state.DesktopAddonsController
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.state.PlaybackMetadata
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.sources.stremio.StremioAddonClient
import com.shintopc.cinova.sources.stremio.StremioStreamItem

@Composable
fun DesktopAddonsScreen(state: DesktopAppState) {
    val controller = state.addons
    var tab by remember { mutableStateOf(0) } // 0 = Stremio Addons, 1 = Repositories & Plugins
    var manifestInput by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var castTarget by remember { mutableStateOf<StremioStreamItem?>(null) }

    LaunchedEffect(controller) {
        if (controller.addons.isEmpty() && !controller.isLoading) {
            controller.loadInitial()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = tab == 0,
                onClick = { tab = 0 },
                label = { Text("Stremio Addons") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = CinovaColors.OrangePrimary.copy(alpha = 0.22f),
                    selectedLabelColor = CinovaColors.OrangeSecondary,
                    labelColor = CinovaColors.TextSecondary,
                ),
            )
            FilterChip(
                selected = tab == 1,
                onClick = { tab = 1 },
                label = { Text("Repositories & Plugins") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = CinovaColors.OrangePrimary.copy(alpha = 0.22f),
                    selectedLabelColor = CinovaColors.OrangeSecondary,
                    labelColor = CinovaColors.TextSecondary,
                ),
            )
        }

        if (tab == 1) {
            DesktopRepositoriesPanel(state)
            return@Column
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = manifestInput,
                onValueChange = { manifestInput = it },
                label = { Text("Stremio addon manifest URL (https://.../manifest.json)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CinovaColors.OrangePrimary,
                    unfocusedBorderColor = CinovaColors.Border,
                    focusedTextColor = CinovaColors.TextPrimary,
                    unfocusedTextColor = CinovaColors.TextPrimary,
                ),
            )
            Button(
                onClick = {
                    val url = manifestInput.trim()
                    if (url.isNotEmpty()) {
                        controller.addAddon(url)
                        manifestInput = ""
                    }
                },
                enabled = manifestInput.isNotBlank() && !controller.isLoading,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CinovaColors.OrangePrimary,
                    contentColor = Color(0xFF0C0D10),
                ),
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add Addon", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = { controller.addAddon(StremioAddonClient.CINEMETA_MANIFEST) },
                enabled = !controller.isLoading,
            ) {
                Text("Add Cinemeta")
            }
        }

        if (controller.isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CinovaColors.OrangePrimary)
        }
        controller.errorMessage?.let { Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall) }
        controller.statusMessage?.let { Text(it, color = CinovaColors.OrangeSecondary, style = MaterialTheme.typography.bodySmall) }

        if (controller.addons.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(controller.addons, key = { it.manifestUrl }) { addon ->
                    val selected = controller.selectedAddon?.manifestUrl == addon.manifestUrl
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = selected,
                            onClick = { controller.selectAddon(addon) },
                            label = { Text(addon.name) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = CinovaColors.OrangePrimary.copy(alpha = 0.22f),
                                selectedLabelColor = CinovaColors.OrangeSecondary,
                                labelColor = CinovaColors.TextSecondary,
                            ),
                        )
                        IconButton(onClick = { controller.removeAddon(addon.manifestUrl) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Remove", tint = CinovaColors.TextTertiary, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
        }

        controller.selectedAddon?.let { addon ->
            if (addon.catalogs.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(addon.catalogs, key = { "${it.type}:${it.id}" }) { cat ->
                            FilterChip(
                                selected = controller.selectedCatalog?.id == cat.id && controller.selectedCatalog?.type == cat.type,
                                onClick = { controller.selectCatalog(cat, searchQuery.ifBlank { null }) },
                                label = { Text("${cat.name} (${cat.type})") },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search catalog…") },
                        singleLine = true,
                        modifier = Modifier.width(240.dp),
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    val cat = controller.selectedCatalog ?: return@IconButton
                                    controller.selectCatalog(cat, searchQuery.ifBlank { null })
                                },
                            ) {
                                Icon(Icons.Default.Search, contentDescription = "Search")
                            }
                        },
                    )
                }
            }
        }

        Row(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(controller.catalogItems, key = { "${it.type}:${it.id}" }) { item ->
                    val active = controller.selectedMeta?.id == item.id
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) CinovaColors.SurfaceElevated else CinovaColors.Surface)
                            .border(1.dp, if (active) CinovaColors.OrangePrimary else CinovaColors.Border, RoundedCornerShape(10.dp))
                            .clickable { controller.loadStreams(item) }
                            .padding(12.dp),
                    ) {
                        Text(item.name, color = CinovaColors.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(item.type.uppercase(), item.releaseInfo).joinToString(" · "),
                            color = CinovaColors.TextSecondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            if (controller.selectedMeta != null) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(CinovaColors.Surface)
                        .border(1.dp, CinovaColors.Border, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Streams — ${controller.selectedMeta?.name.orEmpty()}",
                        style = MaterialTheme.typography.titleMedium,
                        color = CinovaColors.TextPrimary,
                    )
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(controller.streams) { stream ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CinovaColors.SurfaceElevated)
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(stream.title, color = CinovaColors.TextPrimary, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(stream.addonName, color = CinovaColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                                }
                                IconButton(
                                    onClick = {
                                        castTarget = stream
                                        controller.discoverDlnaDevices()
                                    },
                                ) {
                                    Icon(Icons.Default.Cast, contentDescription = "Cast to DLNA TV", tint = CinovaColors.TextSecondary)
                                }
                                Button(
                                    onClick = {
                                        state.playback.open(
                                            request = PlaybackRequest(url = stream.url, headers = stream.headers),
                                            metadata = PlaybackMetadata(
                                                title = controller.selectedMeta?.name ?: stream.title,
                                                subtitle = "${stream.addonName} · ${stream.title}",
                                                isLive = stream.url.contains(".m3u8", ignoreCase = true),
                                            ),
                                        )
                                        state.navigate(DesktopRoute.PLAYER)
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = CinovaColors.OrangePrimary,
                                        contentColor = Color(0xFF0C0D10),
                                    ),
                                ) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Play", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    castTarget?.let { target ->
        DlnaCastDialog(
            controller = controller,
            stream = target,
            title = controller.selectedMeta?.name ?: target.title,
            onDismiss = { castTarget = null },
        )
    }
}

@Composable
private fun DlnaCastDialog(
    controller: DesktopAddonsController,
    stream: StremioStreamItem,
    title: String,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CinovaColors.SurfaceElevated,
        title = { Text("Cast to DLNA Smart TV", color = CinovaColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (controller.isSearchingCast) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = CinovaColors.OrangePrimary)
                        Text("Scanning LAN for DLNA/UPnP TVs…", color = CinovaColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                } else if (controller.dlnaDevices.isEmpty()) {
                    Text("No DLNA MediaRenderer devices found.", color = CinovaColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                } else {
                    controller.dlnaDevices.forEach { device ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(CinovaColors.Surface)
                                .clickable {
                                    controller.castToDevice(device, stream.url, title)
                                    onDismiss()
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.Cast, contentDescription = null, tint = CinovaColors.OrangeSecondary)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(device.name, color = CinovaColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                                if (device.manufacturer.isNotBlank()) {
                                    Text(device.manufacturer, color = CinovaColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { controller.discoverDlnaDevices() }) { Text("Rescan") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
