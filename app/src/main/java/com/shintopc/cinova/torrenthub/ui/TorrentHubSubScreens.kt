/*
 * CINOVA TorrentHub — Details, Bookmarks & History, and Provider Settings Sub-Screens.
 */
package com.shintopc.cinova.torrenthub.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.shintopc.cinova.torrenthub.model.BookmarkedTorrent
import com.shintopc.cinova.torrenthub.model.GetTorrentDetailsResponse
import com.shintopc.cinova.torrenthub.model.SearchProviderInfo
import com.shintopc.cinova.torrenthub.model.SearchProviderSafety
import com.shintopc.cinova.torrenthub.model.TorrentItem
import com.shintopc.cinova.torrenthub.model.TorznabConfig
import com.shintopc.cinova.torrenthub.model.ViewedTorrentEntry
import com.shintopc.cinova.torrenthub.util.TorrentDateParser
import com.shintopc.cinova.ui.theme.LocalMtPalette
import com.shintopc.cinova.ui.theme.SectionTitleStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TorrentDetailsOverlay(
    item: TorrentItem,
    detailsState: GetTorrentDetailsResponse?,
    isLoading: Boolean,
    isBookmarked: Boolean,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onPlayMagnet: (String) -> Unit,
    onCopyMagnet: () -> Unit,
    onShareMagnet: () -> Unit,
    onOpenExternal: () -> Unit,
    onOpenSourcePage: () -> Unit,
    onToggleBookmark: () -> Unit,
) {
    val palette = LocalMtPalette.current
    val details = (detailsState as? GetTorrentDetailsResponse.Success)?.details

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = palette.textPrimary,
                    )
                }
                Text(
                    text = "Torrent Details",
                    style = SectionTitleStyle,
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onToggleBookmark) {
                    Icon(
                        imageVector = if (isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = "Bookmark",
                        tint = if (isBookmarked) palette.accent else palette.textSecondary,
                    )
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.surfaceContainer,
                border = BorderStroke(1.dp, palette.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!details?.posterUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = details.posterUrl,
                            contentDescription = item.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                    }
                    Text(
                        text = details?.name ?: item.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.textPrimary,
                    )
                    Text(
                        text = "Provider: ${item.providerName}" +
                            (item.category?.let { " · ${it.label}" } ?: "") +
                            ((details?.size ?: item.size)?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                    )
                    val seeders = details?.seeders ?: item.seeders
                    val peers = details?.peers ?: item.peers
                    val date = TorrentDateParser.formatDisplay(details?.uploadDate ?: item.uploadDate)
                    if (seeders != null || peers != null || date != null) {
                        Text(
                            text = listOfNotNull(
                                seeders?.let { "Seeders: $it" },
                                peers?.let { "Peers: $it" },
                                date?.let { "Uploaded: $it" },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )
                    }
                }
            }
        }

        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = {
                        val direct = details?.magnetUri
                        if (!direct.isNullOrBlank()) onPlayMagnet(direct) else onPlay()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.onAccent,
                    ),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Play in CINOVA")
                }
                OutlinedButton(onClick = onCopyMagnet) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy Magnet")
                }
                OutlinedButton(onClick = onShareMagnet) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share")
                }
                OutlinedButton(onClick = onOpenExternal) {
                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("External Client")
                }
                if (!item.detailsPageUrl.isNullOrBlank()) {
                    OutlinedButton(onClick = onOpenSourcePage) {
                        Icon(Icons.Outlined.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Source Page")
                    }
                }
            }
        }

        if (isLoading) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = palette.accent)
                }
            }
        } else if (details != null) {
            if (details.screenshotUrls.isNotEmpty()) {
                item {
                    Text("Screenshots", style = SectionTitleStyle, color = palette.textPrimary)
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(details.screenshotUrls) { url ->
                            AsyncImage(
                                model = url,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 220.dp, height = 130.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                            )
                        }
                    }
                }
            }
            if (!details.description.isNullOrBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.surfaceContainer,
                        border = BorderStroke(1.dp, palette.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text("Description", style = SectionTitleStyle, color = palette.textPrimary)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = details.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                            )
                        }
                    }
                }
            }
        } else if (detailsState is GetTorrentDetailsResponse.Error) {
            item {
                Text(
                    text = "Details unavailable: ${detailsState.message}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
            }
        }
    }
}

@Composable
fun BookmarksAndHistoryPane(
    bookmarks: List<BookmarkedTorrent>,
    viewedHistory: List<ViewedTorrentEntry>,
    safeMode: Boolean,
    onOpenDetails: (TorrentItem) -> Unit,
    onPlay: (TorrentItem) -> Unit,
    onCopyMagnet: (TorrentItem) -> Unit,
    onShareMagnet: (TorrentItem) -> Unit,
    onOpenSourcePage: (String?) -> Unit,
    onToggleBookmark: (TorrentItem) -> Unit,
    onClearViewedHistory: () -> Unit,
    onExportBookmarks: () -> Unit,
    onImportBookmarks: (String) -> Unit,
) {
    val palette = LocalMtPalette.current
    var showImportDialog by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }

    val visibleBookmarks = remember(bookmarks, safeMode) {
        bookmarks.map { it.toTorrentItem() }.filter { !safeMode || !it.isNSFW }
    }
    val visibleViewed = remember(viewedHistory, safeMode) {
        viewedHistory.map { it.toTorrentItem() }.filter { !safeMode || !it.isNSFW }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Bookmarks (${visibleBookmarks.size})", style = SectionTitleStyle, color = palette.textPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onExportBookmarks) { Text("Export") }
                    TextButton(onClick = { showImportDialog = true }) { Text("Import") }
                }
            }
        }

        if (visibleBookmarks.isEmpty()) {
            item {
                Text(
                    text = "No bookmarks yet. Tap the bookmark icon on any torrent result.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
            }
        } else {
            items(visibleBookmarks, key = { "bm_${it.id}" }) { item ->
                TorrentResultCard(
                    item = item,
                    isBookmarked = true,
                    onOpenDetails = { onOpenDetails(item) },
                    onPlayInCinova = { onPlay(item) },
                    onCopyMagnet = { onCopyMagnet(item) },
                    onShareMagnet = { onShareMagnet(item) },
                    onOpenSourcePage = { onOpenSourcePage(item.detailsPageUrl) },
                    onToggleBookmark = { onToggleBookmark(item) },
                )
            }
        }

        item {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Recently Viewed (${visibleViewed.size})", style = SectionTitleStyle, color = palette.textPrimary)
                if (visibleViewed.isNotEmpty()) {
                    TextButton(onClick = onClearViewedHistory) { Text("Clear") }
                }
            }
        }

        if (visibleViewed.isEmpty()) {
            item {
                Text(
                    text = "No recently viewed torrents.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                )
            }
        } else {
            items(visibleViewed, key = { "vw_${it.id}" }) { item ->
                TorrentResultCard(
                    item = item,
                    isBookmarked = visibleBookmarks.any { it.id == item.id },
                    onOpenDetails = { onOpenDetails(item) },
                    onPlayInCinova = { onPlay(item) },
                    onCopyMagnet = { onCopyMagnet(item) },
                    onShareMagnet = { onShareMagnet(item) },
                    onOpenSourcePage = { onOpenSourcePage(item.detailsPageUrl) },
                    onToggleBookmark = { onToggleBookmark(item) },
                )
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import Bookmarks JSON") },
            text = {
                OutlinedTextField(
                    value = importText,
                    onValueChange = { importText = it },
                    label = { Text("Paste exported JSON") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(onClick = {
                    onImportBookmarks(importText)
                    importText = ""
                    showImportDialog = false
                }) { Text("Import") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
fun ProviderSettingsPane(
    providers: List<SearchProviderInfo>,
    torznabConfigs: List<TorznabConfig>,
    safeMode: Boolean,
    saveSearchHistory: Boolean,
    isCheckingAvailability: Boolean,
    onToggleSafeMode: (Boolean) -> Unit,
    onToggleSaveHistory: (Boolean) -> Unit,
    onToggleProvider: (String, Boolean) -> Unit,
    onEnableAllProviders: () -> Unit,
    onDisableAllProviders: () -> Unit,
    onCheckAvailability: () -> Unit,
    onSaveTorznab: (name: String, url: String, apiKey: String, existingId: String?) -> Unit,
    onDeleteTorznab: (String) -> Unit,
) {
    val palette = LocalMtPalette.current
    var showTorznabDialog by remember { mutableStateOf(false) }
    var editingConfig by remember { mutableStateOf<TorznabConfig?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SafeModeBanner(
                safeMode = safeMode,
                onToggle = { onToggleSafeMode(!safeMode) },
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.surfaceContainer,
                border = BorderStroke(1.dp, palette.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Save Search History", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                        Text("Keep recent Torrent Hub queries locally", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                    }
                    Switch(checked = saveSearchHistory, onCheckedChange = onToggleSaveHistory)
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Search Providers", style = SectionTitleStyle, color = palette.textPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onCheckAvailability,
                        enabled = !isCheckingAvailability,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isCheckingAvailability) "Checking..." else "Check")
                    }
                    Button(
                        onClick = {
                            editingConfig = null
                            showTorznabDialog = true
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Torznab")
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onEnableAllProviders,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("Enable All")
                }
                OutlinedButton(
                    onClick = onDisableAllProviders,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("Disable All")
                }
            }
        }

        items(providers, key = { it.id }) { info ->
            val lockedBySafeMode = safeMode && info.safety == SearchProviderSafety.Unsafe
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.surfaceContainer,
                border = BorderStroke(1.dp, palette.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = info.name,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.textPrimary,
                                )
                                if (info.isTorznab) {
                                    Text(
                                        text = "TORZNAB",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.accent,
                                    )
                                }
                                when (info.isAvailable) {
                                    true -> Icon(Icons.Filled.CheckCircle, contentDescription = "Online", tint = Color(0xFF69F0AE), modifier = Modifier.size(14.dp))
                                    false -> Icon(Icons.Filled.ErrorOutline, contentDescription = "Offline", tint = Color(0xFFFF8A80), modifier = Modifier.size(14.dp))
                                    null -> Unit
                                }
                            }
                            Text(
                                text = info.url,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (info.isTorznab) {
                            IconButton(onClick = { onDeleteTorznab(info.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = palette.textSecondary)
                            }
                        }
                        Switch(
                            checked = info.isEnabled,
                            enabled = !lockedBySafeMode,
                            onCheckedChange = { onToggleProvider(info.id, it) },
                        )
                    }
                    if (lockedBySafeMode) {
                        Text(
                            text = "Disabled while Safe Mode is active",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )
                    }
                    if (!info.lastError.isNullOrBlank()) {
                        Text(
                            text = "Last error: ${info.lastError}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFFF8A80),
                        )
                    }
                }
            }
        }
    }

    if (showTorznabDialog) {
        TorznabConfigDialog(
            initial = editingConfig,
            onDismiss = { showTorznabDialog = false },
            onSave = { name, url, apiKey ->
                onSaveTorznab(name, url, apiKey, editingConfig?.id)
                showTorznabDialog = false
            },
        )
    }
}

@Composable
private fun TorznabConfigDialog(
    initial: TorznabConfig?,
    onDismiss: () -> Unit,
    onSave: (name: String, url: String, apiKey: String) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var url by remember { mutableStateOf(initial?.url ?: "") }
    var apiKey by remember { mutableStateOf(initial?.apiKey ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add Torznab / Jackett / Prowlarr" else "Edit Torznab Provider") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Provider Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Torznab API URL") },
                    placeholder = { Text("https://host/api/v2.0/indexers/all/results/torznab") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(name, url, apiKey) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
