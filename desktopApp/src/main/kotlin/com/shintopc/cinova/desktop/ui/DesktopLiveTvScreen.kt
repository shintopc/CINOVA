package com.shintopc.cinova.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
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
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shintopc.cinova.desktop.network.DesktopNetwork
import com.shintopc.cinova.desktop.player.DesktopPlayerPane
import com.shintopc.cinova.desktop.player.PlaybackRequest
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.state.LiveTvController
import com.shintopc.cinova.desktop.state.PlaybackMetadata
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.stream.IPTVChannel

@Composable
fun DesktopLiveTvScreen(state: DesktopAppState) {
    val liveTv = state.liveTv
    var showAddDialog by remember { mutableStateOf(false) }

    LaunchedEffect(liveTv) {
        if (liveTv.playlists.isEmpty() && !liveTv.isLoading) {
            liveTv.loadInitial()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!state.playback.isFullscreen) {
            PlaylistToolbar(
                liveTv = liveTv,
                onOpenAddDialog = { showAddDialog = true },
            )
        }

        if (!state.playback.isFullscreen && liveTv.isLoading) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(3.dp),
                color = CinovaColors.OrangePrimary,
                trackColor = CinovaColors.SurfaceElevated,
            )
        }

        if (!state.playback.isFullscreen) liveTv.errorMessage?.let { err ->
            StatusBanner(
                text = err,
                isError = true,
                actionLabel = if (liveTv.playlists.isNotEmpty()) "Retry" else null,
                onAction = { liveTv.launchRefresh() },
                onDismiss = liveTv::dismissError,
            )
        }

        if (!state.playback.isFullscreen) liveTv.statusMessage?.let { msg ->
            StatusBanner(
                text = msg,
                isError = false,
                actionLabel = null,
                onAction = {},
                onDismiss = liveTv::dismissStatus,
            )
        }

        liveTv.selectedChannel?.let { channel ->
            DesktopPlayerPane(
                controller = state.playback,
                request = PlaybackRequest.from(channel),
                metadata = PlaybackMetadata(
                    title = channel.name,
                    subtitle = buildString {
                        append(channel.group)
                        channel.language?.let { append(" · ").append(it) }
                        channel.tvgId?.let { append(" · EPG: ").append(it) }
                    },
                    logoUrl = channel.logoUrl,
                    isLive = true,
                    contentType = "Live TV",
                ),
                isFavourite = channel.id in liveTv.favouriteIds,
                onToggleFavourite = { liveTv.toggleFavourite(channel) },
                onClose = { state.playback.requestFullscreen(false); liveTv.selectChannel(null) },
            )
        }

        if (!state.playback.isFullscreen && liveTv.playlists.isEmpty() && !liveTv.isLoading) {
            EmptyPlaylistsState(onAddClick = { showAddDialog = true })
        } else if (!state.playback.isFullscreen) {
            FilterSection(liveTv = liveTv)

            val channels = liveTv.filteredChannels
            if (channels.isEmpty() && !liveTv.isLoading) {
                EmptyFilteredState(onClearFilters = liveTv::clearFilters)
            } else {
                ChannelGrid(
                    channels = channels,
                    favouriteIds = liveTv.favouriteIds,
                    selectedChannelId = liveTv.selectedChannel?.id,
                    onChannelClick = liveTv::selectChannel,
                    onToggleFavourite = liveTv::toggleFavourite,
                )
            }
        }
    }

    if (showAddDialog) {
        AddPlaylistDialog(
            onDismiss = { showAddDialog = false },
            onAddRemote = { url, name ->
                showAddDialog = false
                liveTv.launchAddRemotePlaylist(url, name)
            },
            onAddLocal = { path, name ->
                showAddDialog = false
                liveTv.launchAddLocalPlaylist(path, name)
            },
        )
    }
}

@Composable
private fun PlaylistToolbar(
    liveTv: LiveTvController,
    onOpenAddDialog: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("all_playlists") {
                FilterChip(
                    selected = liveTv.selectedPlaylistId == null,
                    onClick = { liveTv.selectPlaylist(null) },
                    leadingIcon = { Icon(Icons.Default.LiveTv, null, modifier = Modifier.size(15.dp)) },
                    label = { Text("All Playlists (${liveTv.playlists.size})") },
                    colors = chipColors(),
                )
            }
            items(liveTv.playlists, key = { it.id }) { playlist ->
                val selected = liveTv.selectedPlaylistId == playlist.id
                FilterChip(
                    selected = selected,
                    onClick = { liveTv.selectPlaylist(playlist.id) },
                    label = {
                        Text(
                            "${playlist.name} (${playlist.channelCount})",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailingIcon = if (selected) {
                        {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Remove playlist",
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { liveTv.launchRemovePlaylist(playlist.id) },
                            )
                        }
                    } else null,
                    colors = chipColors(),
                )
            }
        }

        OutlinedButton(
            onClick = liveTv::launchRefresh,
            enabled = !liveTv.isLoading && liveTv.playlists.isNotEmpty(),
            shape = RoundedCornerShape(10.dp),
        ) {
            if (liveTv.isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = CinovaColors.OrangePrimary)
            } else {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(6.dp))
            Text("Refresh")
        }

        Button(
            onClick = onOpenAddDialog,
            colors = ButtonDefaults.buttonColors(
                containerColor = CinovaColors.OrangePrimary,
                contentColor = Color(0xFF0C0D10),
            ),
            shape = RoundedCornerShape(10.dp),
        ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Add Playlist", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun FilterSection(liveTv: LiveTvController) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = liveTv.searchQuery,
                onValueChange = liveTv::updateSearch,
                placeholder = { Text("Search channels, groups, languages…", color = CinovaColors.TextTertiary) },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = CinovaColors.OrangeSecondary) },
                trailingIcon = if (liveTv.searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { liveTv.updateSearch("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search", tint = CinovaColors.TextSecondary)
                        }
                    }
                } else null,
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CinovaColors.OrangePrimary,
                    unfocusedBorderColor = CinovaColors.Border,
                    focusedTextColor = CinovaColors.TextPrimary,
                    unfocusedTextColor = CinovaColors.TextPrimary,
                ),
                modifier = Modifier.weight(1f),
            )

            FilterChip(
                selected = liveTv.favouritesOnly,
                onClick = liveTv::toggleFavouritesOnly,
                leadingIcon = {
                    Icon(
                        imageVector = if (liveTv.favouritesOnly) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = { Text("Favourites (${liveTv.favouriteIds.size})") },
                colors = chipColors(),
            )
        }

        val groups = liveTv.availableGroups
        if (groups.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item("all_groups") {
                    FilterChip(
                        selected = liveTv.selectedGroup == null,
                        onClick = { liveTv.selectGroup(null) },
                        label = { Text("All Groups") },
                        colors = chipColors(),
                    )
                }
                items(groups, key = { it.name }) { group ->
                    FilterChip(
                        selected = liveTv.selectedGroup.equals(group.name, ignoreCase = true),
                        onClick = {
                            val next = if (liveTv.selectedGroup.equals(group.name, ignoreCase = true)) null else group.name
                            liveTv.selectGroup(next)
                        },
                        label = { Text("${group.name} (${group.channelCount})") },
                        colors = chipColors(),
                    )
                }
            }
        }

        val languages = liveTv.availableLanguages
        if (languages.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item("all_langs") {
                    FilterChip(
                        selected = liveTv.selectedLanguage == null,
                        onClick = { liveTv.selectLanguage(null) },
                        label = { Text("All Languages") },
                        colors = chipColors(),
                    )
                }
                items(languages, key = { it.first }) { (lang, count) ->
                    FilterChip(
                        selected = liveTv.selectedLanguage.equals(lang, ignoreCase = true),
                        onClick = {
                            val next = if (liveTv.selectedLanguage.equals(lang, ignoreCase = true)) null else lang
                            liveTv.selectLanguage(next)
                        },
                        label = { Text("$lang ($count)") },
                        colors = chipColors(),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChannelGrid(
    channels: List<IPTVChannel>,
    favouriteIds: Set<String>,
    selectedChannelId: String?,
    onChannelClick: (IPTVChannel) -> Unit,
    onToggleFavourite: (IPTVChannel) -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val columns = when {
            maxWidth >= 1120.dp -> 4
            maxWidth >= 820.dp -> 3
            maxWidth >= 520.dp -> 2
            else -> 1
        }
        val rows = remember(channels, columns) { channels.chunked(columns) }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(rows, key = { row -> row.first().id }) { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    rowItems.forEach { channel ->
                        ChannelCard(
                            channel = channel,
                            isFavourite = channel.id in favouriteIds,
                            isSelected = channel.id == selectedChannelId,
                            onClick = { onChannelClick(channel) },
                            onToggleFavourite = { onToggleFavourite(channel) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(columns - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelCard(
    channel: IPTVChannel,
    isFavourite: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onToggleFavourite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var logoBitmap by remember(channel.logoUrl) { mutableStateOf<ImageBitmap?>(DesktopNetwork.imageCache.peek(channel.logoUrl)) }
    LaunchedEffect(channel.logoUrl) {
        if (logoBitmap == null && !channel.logoUrl.isNullOrBlank()) {
            logoBitmap = DesktopNetwork.imageCache.load(channel.logoUrl)
        }
    }

    val borderColor = if (isSelected) CinovaColors.OrangePrimary else CinovaColors.Border
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(CinovaColors.Surface)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(CinovaColors.SurfaceElevated)
                .border(1.dp, CinovaColors.Border, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = logoBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = channel.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(4.dp),
                )
            } else {
                Text(
                    text = channel.name.trim().take(2).uppercase().ifBlank { "TV" },
                    style = MaterialTheme.typography.titleSmall,
                    color = CinovaColors.OrangeSecondary,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = channel.name,
                style = MaterialTheme.typography.titleSmall,
                color = CinovaColors.TextPrimary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                channel.group,
                channel.language,
                channel.country,
            ).joinToString(" · ")
            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall,
                color = CinovaColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        IconButton(onClick = onToggleFavourite, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = if (isFavourite) Icons.Default.Star else Icons.Default.StarBorder,
                contentDescription = if (isFavourite) "Remove from favourites" else "Add to favourites",
                tint = if (isFavourite) CinovaColors.OrangePrimary else CinovaColors.TextTertiary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SelectedChannelBanner(
    channel: IPTVChannel,
    isFavourite: Boolean,
    onToggleFavourite: () -> Unit,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CinovaColors.SurfaceElevated)
            .border(1.dp, CinovaColors.OrangePrimary.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = channel.name,
                style = MaterialTheme.typography.titleMedium,
                color = CinovaColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = buildString {
                    append(channel.group)
                    channel.language?.let { append(" · ").append(it) }
                    channel.tvgId?.let { append(" · EPG: ").append(it) }
                    if (channel.headers.isNotEmpty() || channel.userAgent != null) {
                        append(" · Custom headers")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = CinovaColors.OrangeSecondary,
            )
            Text(
                text = "Stream: ${channel.streamUrl} (Playback coming in Stage 4C)",
                style = MaterialTheme.typography.bodySmall,
                color = CinovaColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onToggleFavourite) {
            Icon(
                imageVector = if (isFavourite) Icons.Default.Star else Icons.Default.StarBorder,
                contentDescription = "Toggle favourite",
                tint = if (isFavourite) CinovaColors.OrangePrimary else CinovaColors.TextSecondary,
            )
        }
        IconButton(onClick = onClose) {
            Icon(Icons.Default.Close, contentDescription = "Close", tint = CinovaColors.TextSecondary)
        }
    }
}

@Composable
private fun StatusBanner(
    text: String,
    isError: Boolean,
    actionLabel: String?,
    onAction: () -> Unit,
    onDismiss: () -> Unit,
) {
    val borderColor = if (isError) Color(0xFFD64550) else CinovaColors.OrangePrimary.copy(alpha = 0.45f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(CinovaColors.SurfaceElevated)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (isError) Color(0xFFFF8A93) else CinovaColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null) {
            TextButton(onClick = onAction) {
                Text(actionLabel, color = CinovaColors.OrangePrimary)
            }
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = CinovaColors.TextSecondary, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun EmptyPlaylistsState(onAddClick: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(CinovaColors.Surface)
                .border(1.dp, CinovaColors.Border, RoundedCornerShape(16.dp))
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.LiveTv,
                contentDescription = null,
                tint = CinovaColors.OrangePrimary,
                modifier = Modifier.size(44.dp),
            )
            Text(
                text = "No IPTV Playlists Added",
                style = MaterialTheme.typography.titleLarge,
                color = CinovaColors.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Import an M3U or M3U Plus playlist from a remote URL or local file to browse live channels.",
                style = MaterialTheme.typography.bodyMedium,
                color = CinovaColors.TextSecondary,
            )
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onAddClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CinovaColors.OrangePrimary,
                    contentColor = Color(0xFF0C0D10),
                ),
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add M3U Playlist", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun EmptyFilteredState(onClearFilters: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "No channels match the current filters.",
                style = MaterialTheme.typography.titleMedium,
                color = CinovaColors.TextSecondary,
            )
            OutlinedButton(onClick = onClearFilters) {
                Text("Clear Filters")
            }
        }
    }
}

@Composable
private fun AddPlaylistDialog(
    onDismiss: () -> Unit,
    onAddRemote: (url: String, name: String?) -> Unit,
    onAddLocal: (path: String, name: String?) -> Unit,
) {
    var isRemote by remember { mutableStateOf(true) }
    var location by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CinovaColors.Surface,
        titleContentColor = CinovaColors.TextPrimary,
        textContentColor = CinovaColors.TextSecondary,
        title = { Text("Add M3U / IPTV Playlist", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isRemote,
                        onClick = { isRemote = true },
                        label = { Text("Remote URL") },
                        colors = chipColors(),
                    )
                    FilterChip(
                        selected = !isRemote,
                        onClick = { isRemote = false },
                        label = { Text("Local File") },
                        colors = chipColors(),
                    )
                }

                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text(if (isRemote) "Playlist URL (https://...)" else "File Path (C:\\...\\.m3u)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist Name (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = location.trim()
                    val optName = name.trim().ifBlank { null }
                    if (isRemote) onAddRemote(trimmed, optName) else onAddLocal(trimmed, optName)
                },
                enabled = location.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CinovaColors.OrangePrimary,
                    contentColor = Color(0xFF0C0D10),
                ),
            ) {
                Text("Import", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = CinovaColors.TextSecondary)
            }
        },
    )
}

@Composable
private fun chipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = CinovaColors.OrangePrimary,
    selectedLabelColor = Color(0xFF0C0D10),
    selectedLeadingIconColor = Color(0xFF0C0D10),
    selectedTrailingIconColor = Color(0xFF0C0D10),
)
