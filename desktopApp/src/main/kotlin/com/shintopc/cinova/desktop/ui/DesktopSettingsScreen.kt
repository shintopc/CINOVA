package com.shintopc.cinova.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shintopc.cinova.desktop.components.GlassPanel
import com.shintopc.cinova.desktop.navigation.DesktopRoute
import com.shintopc.cinova.desktop.player.MpvConfiguration
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.storage.DesktopStorage
import com.shintopc.cinova.desktop.storage.WindowsAppPaths
import com.shintopc.cinova.desktop.theme.CinovaColors
import java.io.File

private enum class SettingsCategory(val label: String, val icon: ImageVector) {
    GENERAL("General", Icons.Default.Settings),
    APPEARANCE("Appearance", Icons.Default.Palette),
    PLAYBACK("Playback", Icons.Default.PlayCircle),
    LIVE_TV("Live TV", Icons.Default.LiveTv),
    STORAGE("Storage", Icons.Default.Storage),
    SHORTCUTS("Shortcuts", Icons.Default.Keyboard),
    ABOUT("About CINOVA", Icons.Default.Info),
}

@Composable
fun DesktopSettingsScreen(state: DesktopAppState) {
    var selectedCategory by remember { mutableStateOf(SettingsCategory.GENERAL) }
    val mpvConfig = remember { MpvConfiguration() }
    val resolvedPaths = remember { runCatching { DesktopStorage.paths }.getOrElse { WindowsAppPaths.resolve() } }
    val mpvPath = remember(mpvConfig, resolvedPaths) {
        mpvConfig.libraryPath?.takeIf { it.isNotBlank() }
            ?: File(resolvedPaths.dataDir, "native/win-x64/libmpv-2.dll").absolutePath
    }
    val mpvFound = remember(mpvPath) { File(mpvPath).isFile }

    Row(
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Left category navigation
        GlassPanel(
            modifier = Modifier.width(216.dp).fillMaxHeight(),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "SETTINGS",
                    style = MaterialTheme.typography.labelMedium,
                    color = CinovaColors.TextTertiary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
                SettingsCategory.entries.forEach { cat ->
                    val active = cat == selectedCategory
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) CinovaColors.OrangePrimary.copy(alpha = 0.16f) else Color.Transparent)
                            .border(
                                1.dp,
                                if (active) CinovaColors.OrangePrimary.copy(alpha = 0.45f) else Color.Transparent,
                                RoundedCornerShape(10.dp),
                            )
                            .clickable { selectedCategory = cat }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            cat.icon,
                            contentDescription = cat.label,
                            tint = if (active) CinovaColors.OrangeSecondary else CinovaColors.TextSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = cat.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (active) CinovaColors.TextPrimary else CinovaColors.TextSecondary,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }
        }

        // Right category content panel
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (selectedCategory) {
                SettingsCategory.GENERAL -> {
                    item("window") {
                        SettingsCard(
                            title = "Minimum Window Size",
                            detail = "1100 × 700 (Resizable · Press F for Fullscreen, Esc to exit)",
                        )
                    }
                    item("default_route") {
                        GlassPanel(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Default Startup Screen", style = MaterialTheme.typography.titleMedium, color = CinovaColors.TextPrimary)
                                Text(
                                    "Choose which view opens when CINOVA Desktop starts.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CinovaColors.TextSecondary,
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(
                                        listOf(
                                            DesktopRoute.HOME,
                                            DesktopRoute.LIVE_TV,
                                            DesktopRoute.MOVIES,
                                            DesktopRoute.SERIES,
                                            DesktopRoute.PLAYER,
                                            DesktopRoute.ADDONS,
                                            DesktopRoute.SMB,
                                        ),
                                        key = { it.name },
                                    ) { route ->
                                        FilterChip(
                                            selected = state.uiPrefs.defaultRoute == route,
                                            onClick = { state.uiPrefs.updateDefaultRoute(route) },
                                            label = { Text(route.label) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = CinovaColors.OrangePrimary.copy(alpha = 0.22f),
                                                selectedLabelColor = CinovaColors.OrangeSecondary,
                                                labelColor = CinovaColors.TextSecondary,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                SettingsCategory.APPEARANCE -> {
                    item("theme") {
                        SettingsCard(
                            title = "Theme",
                            detail = "CINOVA Cinematic Glassmorphism Hybrid — Charcoal (#0C0D10) & Orange (#FF7A00)",
                        )
                    }
                    item("sidebar_pref") {
                        SettingsToggleCard(
                            title = "Collapsed Sidebar",
                            detail = "Keep the navigation rail compact (icons with hover tooltips). Persists across restarts.",
                            checked = state.uiPrefs.sidebarCollapsed,
                            onCheckedChange = state.uiPrefs::updateSidebarCollapsed,
                        )
                    }
                    item("animations_pref") {
                        SettingsToggleCard(
                            title = "Balanced Animations",
                            detail = "Enable smooth sidebar, hover, hero entrance, and page transitions.",
                            checked = state.uiPrefs.animationsEnabled,
                            onCheckedChange = state.uiPrefs::updateAnimationsEnabled,
                        )
                    }
                    item("density_pref") {
                        SettingsToggleCard(
                            title = "Compact UI Density",
                            detail = "Tighter vertical spacing and padding for smaller desktop screens.",
                            checked = state.uiPrefs.compactDensity,
                            onCheckedChange = state.uiPrefs::updateCompactDensity,
                        )
                    }
                }

                SettingsCategory.PLAYBACK -> {
                    item("mpv_status") {
                        SettingsCard(
                            title = "Embedded Player (libmpv)",
                            detail = "Status: ${if (mpvFound) "DLL found" else "DLL not found (set -Dmpv.library.path or MPV_LIBRARY_PATH)"}\n" +
                                "Path: $mpvPath",
                        )
                    }
                    item("mpv_pipeline") {
                        SettingsCard(
                            title = "Rendering & Audio Pipeline",
                            detail = "Video Output: ${mpvConfig.vo} · Hardware Decoding: ${mpvConfig.hwdec} · Audio Output: ${mpvConfig.ao}",
                        )
                    }
                }

                SettingsCategory.LIVE_TV -> {
                    item("playlists") {
                        SettingsCard(
                            title = "Loaded IPTV Playlists",
                            detail = "${state.liveTv.playlists.size} playlist(s) configured · Open Live TV (Ctrl+2) to add, refresh, or filter channels.",
                        )
                    }
                }

                SettingsCategory.STORAGE -> {
                    item("paths") {
                        SettingsCard(
                            title = "Data & Cache Directories",
                            detail = "Data: ${resolvedPaths.dataDir.absolutePath}\nCache: ${resolvedPaths.cacheDir.absolutePath}",
                        )
                    }
                }

                SettingsCategory.SHORTCUTS -> {
                    item("nav_shortcuts") {
                        SettingsCard(
                            title = "Navigation Shortcuts",
                            detail = "Ctrl+1 Home · Ctrl+2 Live TV · Ctrl+3 Movies · Ctrl+4 Series · Ctrl+5 Search\n" +
                                "Ctrl+6 Settings · Ctrl+7 Player · Ctrl+8 Profiles · Ctrl+9 Addons & Cast · Ctrl+0 SMB Shares",
                        )
                    }
                    item("player_shortcuts") {
                        SettingsCard(
                            title = "Playback Shortcuts",
                            detail = "Space Play/Pause · F Fullscreen · M Mute · Left/Right Seek (±10s, Shift ±30s) · Up/Down Volume · Esc Exit Fullscreen/Preview",
                        )
                    }
                }

                SettingsCategory.ABOUT -> {
                    item("about") {
                        SettingsCard(
                            title = "CINOVA Windows Desktop",
                            detail = "Version 1.0.0 · Built with Kotlin, Compose Multiplatform Desktop, Shared Core & libmpv.\n" +
                                "Licensed under GNU GPL v3.0 · Developed by Shinto PC.",
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, detail: String) {
    GlassPanel(modifier = Modifier.fillMaxWidth()) {
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium, color = CinovaColors.TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(detail, style = MaterialTheme.typography.bodySmall, color = CinovaColors.TextSecondary)
        }
    }
}

@Composable
private fun SettingsToggleCard(
    title: String,
    detail: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    GlassPanel(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = CinovaColors.TextPrimary)
                Spacer(Modifier.height(4.dp))
                Text(detail, style = MaterialTheme.typography.bodySmall, color = CinovaColors.TextSecondary)
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color(0xFF0C0D10),
                    checkedTrackColor = CinovaColors.OrangePrimary,
                    uncheckedThumbColor = CinovaColors.TextSecondary,
                    uncheckedTrackColor = CinovaColors.SurfaceElevated,
                ),
            )
        }
    }
}
