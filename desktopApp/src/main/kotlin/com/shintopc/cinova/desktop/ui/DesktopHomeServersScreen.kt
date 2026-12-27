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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shintopc.cinova.desktop.components.GlassButton
import com.shintopc.cinova.desktop.navigation.DesktopRoute
import com.shintopc.cinova.desktop.network.DesktopNetwork
import com.shintopc.cinova.desktop.player.PlaybackRequest
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.state.PlaybackMetadata
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.network.createDefaultHttpClientProvider
import com.shintopc.cinova.sources.servers.JellyfinEmbyClient
import com.shintopc.cinova.sources.servers.PlexHomeClient
import com.shintopc.cinova.sources.servers.ServerEntry
import com.shintopc.cinova.sources.servers.WebDavClient
import kotlinx.coroutines.launch

private enum class HomeServerTab(val label: String) {
    SMB("SMB Shares"),
    JELLYFIN("Jellyfin"),
    EMBY("Emby"),
    PLEX("Plex"),
    WEBDAV("WebDAV"),
}

@Composable
fun DesktopHomeServersScreen(state: DesktopAppState) {
    var activeTab by remember { mutableStateOf(HomeServerTab.SMB) }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(HomeServerTab.entries, key = { it.name }) { tab ->
                FilterChip(
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    label = { Text(tab.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CinovaColors.OrangePrimary.copy(alpha = 0.22f),
                        selectedLabelColor = CinovaColors.OrangeSecondary,
                        labelColor = CinovaColors.TextSecondary,
                    ),
                )
            }
        }

        when (activeTab) {
            HomeServerTab.SMB -> if (state.ecosystemAccess.isEnabled(com.shintopc.cinova.desktop.state.EcosystemId.SMB)) DesktopSmbScreen(state) else DisabledServerNotice("SMB Shares")
            HomeServerTab.JELLYFIN -> if (state.ecosystemAccess.isEnabled(com.shintopc.cinova.desktop.state.EcosystemId.JELLYFIN)) JellyfinEmbyPane(state, label = "Jellyfin") else DisabledServerNotice("Jellyfin")
            HomeServerTab.EMBY -> if (state.ecosystemAccess.isEnabled(com.shintopc.cinova.desktop.state.EcosystemId.EMBY)) JellyfinEmbyPane(state, label = "Emby") else DisabledServerNotice("Emby")
            HomeServerTab.PLEX -> if (state.ecosystemAccess.isEnabled(com.shintopc.cinova.desktop.state.EcosystemId.PLEX)) PlexPane(state) else DisabledServerNotice("Plex")
            HomeServerTab.WEBDAV -> if (state.ecosystemAccess.isEnabled(com.shintopc.cinova.desktop.state.EcosystemId.WEBDAV)) WebDavPane(state) else DisabledServerNotice("WebDAV")
        }
    }
}

@Composable
private fun DisabledServerNotice(name: String) {
    com.shintopc.cinova.desktop.components.GlassPanel(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "$name is disabled. Enable it in Settings → Developer Options → Ecosystem & Extension Control.",
            color = CinovaColors.OrangeSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun JellyfinEmbyPane(state: DesktopAppState, label: String) {
    val scope = rememberCoroutineScope()
    val client = remember { JellyfinEmbyClient(DesktopNetwork.clientOrNull() ?: createDefaultHttpClientProvider()) }
    var serverUrl by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var session by remember { mutableStateOf<JellyfinEmbyClient.AuthSession?>(null) }
    var entries by remember { mutableStateOf<List<ServerEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = serverUrl, onValueChange = { serverUrl = it },
                label = { Text("$label URL (http://host:8096)") }, singleLine = true,
                modifier = Modifier.weight(2f), colors = serverFieldColors(),
            )
            OutlinedTextField(
                value = username, onValueChange = { username = it },
                label = { Text("Username") }, singleLine = true,
                modifier = Modifier.weight(1f), colors = serverFieldColors(),
            )
            OutlinedTextField(
                value = password, onValueChange = { password = it },
                label = { Text("Password") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.weight(1f), colors = serverFieldColors(),
            )
            GlassButton(
                onClick = {
                    loading = true; error = null; status = null
                    scope.launch {
                        client.authenticate(serverUrl, username, password).onSuccess {
                            session = it
                            status = "Connected to $label server."
                        }.onFailure { error = it.message ?: "Authentication failed" }
                        loading = false
                    }
                },
                primary = true,
                enabled = serverUrl.isNotBlank() && username.isNotBlank(),
            ) { Text("Connect", color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold) }
        }

        if (session != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    label = { Text("Search $label library…") }, singleLine = true,
                    modifier = Modifier.weight(1f), colors = serverFieldColors(),
                )
                GlassButton(
                    onClick = {
                        val active = session ?: return@GlassButton
                        loading = true; error = null
                        scope.launch {
                            client.searchItems(serverUrl, active, query.trim()).onSuccess {
                                entries = it
                                status = "Found ${it.size} item(s)."
                            }.onFailure { error = it.message ?: "Search failed" }
                            loading = false
                        }
                    },
                    primary = true,
                ) {
                    Icon(Icons.Default.Search, null, tint = Color(0xFF0C0D10), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Search", color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold)
                }
            }
        }

        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = CinovaColors.OrangePrimary)
        error?.let { Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall) }
        status?.let { Text(it, color = CinovaColors.OrangeSecondary, style = MaterialTheme.typography.bodySmall) }

        ServerEntryList(entries = entries, state = state, label = label)
    }
}

@Composable
private fun PlexPane(state: DesktopAppState) {
    val scope = rememberCoroutineScope()
    val client = remember { PlexHomeClient(DesktopNetwork.clientOrNull() ?: createDefaultHttpClientProvider()) }
    var serverUrl by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<ServerEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = serverUrl, onValueChange = { serverUrl = it },
                label = { Text("Plex URL (http://host:32400)") }, singleLine = true,
                modifier = Modifier.weight(2f), colors = serverFieldColors(),
            )
            OutlinedTextField(
                value = token, onValueChange = { token = it },
                label = { Text("X-Plex-Token") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.weight(1f), colors = serverFieldColors(),
            )
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                label = { Text("Search") }, singleLine = true,
                modifier = Modifier.weight(1f), colors = serverFieldColors(),
            )
            GlassButton(
                onClick = {
                    loading = true; error = null
                    scope.launch {
                        client.search(serverUrl, token, query.trim()).onSuccess { entries = it }
                            .onFailure { error = it.message ?: "Plex search failed" }
                        loading = false
                    }
                },
                primary = true,
                enabled = serverUrl.isNotBlank() && token.isNotBlank() && query.isNotBlank(),
            ) { Text("Search", color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold) }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = CinovaColors.OrangePrimary)
        error?.let { Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall) }
        ServerEntryList(entries = entries, state = state, label = "Plex")
    }
}

@Composable
private fun WebDavPane(state: DesktopAppState) {
    val scope = rememberCoroutineScope()
    val client = remember { WebDavClient(DesktopNetwork.clientOrNull() ?: createDefaultHttpClientProvider()) }
    var baseUrl by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<ServerEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun browse(url: String) {
        loading = true; error = null
        scope.launch {
            client.list(url, username, password).onSuccess {
                baseUrl = url
                entries = it
            }.onFailure { error = it.message ?: "WebDAV error" }
            loading = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = baseUrl, onValueChange = { baseUrl = it },
                label = { Text("WebDAV URL (https://host/dav/)") }, singleLine = true,
                modifier = Modifier.weight(2f), colors = serverFieldColors(),
            )
            OutlinedTextField(
                value = username, onValueChange = { username = it },
                label = { Text("Username") }, singleLine = true,
                modifier = Modifier.weight(1f), colors = serverFieldColors(),
            )
            OutlinedTextField(
                value = password, onValueChange = { password = it },
                label = { Text("Password") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.weight(1f), colors = serverFieldColors(),
            )
            GlassButton(
                onClick = { browse(baseUrl) },
                primary = true,
                enabled = baseUrl.isNotBlank(),
            ) { Text("Browse", color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold) }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = CinovaColors.OrangePrimary)
        error?.let { Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall) }
        ServerEntryList(entries = entries, state = state, label = "WebDAV", onOpenFolder = { browse(it.id) })
    }
}

@Composable
private fun ServerEntryList(
    entries: List<ServerEntry>,
    state: DesktopAppState,
    label: String,
    onOpenFolder: ((ServerEntry) -> Unit)? = null,
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
        items(entries, key = { it.id }) { entry ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(CinovaColors.Surface)
                    .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(10.dp))
                    .clickable(enabled = entry.isDirectory && onOpenFolder != null) { onOpenFolder?.invoke(entry) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (entry.isDirectory) {
                    Icon(Icons.Default.Folder, null, tint = CinovaColors.OrangeSecondary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(entry.name, color = CinovaColors.TextPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val meta = listOfNotNull(label, entry.year?.toString()).joinToString(" · ")
                    Text(meta, color = CinovaColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                }
                entry.streamUrl?.let { url ->
                    GlassButton(
                        onClick = {
                            state.playback.open(
                                request = PlaybackRequest(url = url, headers = entry.headers),
                                metadata = PlaybackMetadata(title = entry.name, subtitle = label, isLive = false, contentType = label),
                            )
                            state.navigate(DesktopRoute.PLAYER)
                        },
                        primary = true,
                    ) {
                        Icon(Icons.Default.PlayArrow, null, tint = Color(0xFF0C0D10), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Play", color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun serverFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = CinovaColors.OrangePrimary,
    unfocusedBorderColor = CinovaColors.GlassBorder,
    focusedTextColor = CinovaColors.TextPrimary,
    unfocusedTextColor = CinovaColors.TextPrimary,
)
