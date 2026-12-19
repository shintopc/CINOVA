package com.shintopc.cinova.desktop.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tv
import androidx.compose.ui.graphics.vector.ImageVector

enum class DesktopRoute(
    val label: String,
    val subtitle: String,
    val icon: ImageVector,
    val shortcutHint: String,
) {
    HOME("Home", "Overview, continue watching & featured picks", Icons.Default.Home, "Ctrl+1"),
    LIVE_TV("Live TV", "IPTV channel lineup & language filters", Icons.Default.LiveTv, "Ctrl+2"),
    MOVIES("Movies", "Curated films & 4K releases", Icons.Default.Movie, "Ctrl+3"),
    SERIES("Series", "Popular shows & continuing episodes", Icons.Default.Tv, "Ctrl+4"),
    SEARCH("Search", "Find titles, channels, and genres", Icons.Default.Search, "Ctrl+5"),
    SETTINGS("Settings", "Desktop appearance, storage & shortcuts", Icons.Default.Settings, "Ctrl+6"),
    PLAYER("Player", "Play local video files & stream URLs via libmpv", Icons.Default.PlayCircle, "Ctrl+7"),
    PROFILES("Profiles", "Local profiles, content mode & PIN lock", Icons.Default.Person, "Ctrl+8"),
    ADDONS("Addons & Cast", "Stremio HTTP addons & DLNA Smart TV casting", Icons.Default.Extension, "Ctrl+9"),
    SMB("Home Servers", "SMB, Jellyfin, Emby, Plex & WebDAV", Icons.Default.FolderShared, "Ctrl+0"),
    TORRENTS("Torrents", "Search pure-HTTP torrent providers & magnets", Icons.Default.CloudDownload, "Ctrl+T"),
    WATCHLIST("Watchlist", "Saved movies, series & continue watching", Icons.Default.Bookmark, "Ctrl+W"),
    DOWNLOADS("Downloads", "Download queue & offline media library", Icons.Default.Download, "Ctrl+D"),
    DETAILS("Details", "Media details, seasons, episodes & streams", Icons.Default.Movie, ""),
}
