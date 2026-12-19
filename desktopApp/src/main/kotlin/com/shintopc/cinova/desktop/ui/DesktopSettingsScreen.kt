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
import androidx.compose.material.icons.filled.Build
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
import com.shintopc.cinova.desktop.security.WindowsDpapiSecretBox
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.state.EcosystemId
import com.shintopc.cinova.desktop.storage.DesktopStorage
import com.shintopc.cinova.desktop.storage.WindowsAppPaths
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.sources.model.CinovaEcosystem
import java.io.File

private enum class SettingsCategory(val label: String, val icon: ImageVector) {
    GENERAL("General", Icons.Default.Settings),
    APPEARANCE("Appearance", Icons.Default.Palette),
    PLAYBACK("Playback", Icons.Default.PlayCircle),
    LIVE_TV("Live TV", Icons.Default.LiveTv),
    STORAGE("Storage", Icons.Default.Storage),
    SHORTCUTS("Shortcuts", Icons.Default.Keyboard),
    DEVELOPER("Developer", Icons.Default.Build),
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
                val visibleCategories = SettingsCategory.entries.filter {
                    it != SettingsCategory.DEVELOPER || state.ecosystemAccess.developerOptionsUnlocked
                }
                if (selectedCategory == SettingsCategory.DEVELOPER && !state.ecosystemAccess.developerOptionsUnlocked) {
                    selectedCategory = SettingsCategory.GENERAL
                }
                visibleCategories.forEach { cat ->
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
                    item("tmdb_config") {
                        var apiKeyInput by remember { mutableStateOf("") }
                        var showKey by remember { mutableStateOf(false) }
                        GlassPanel(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("TMDB Discovery API Key", style = MaterialTheme.typography.titleMedium, color = CinovaColors.TextPrimary)
                                Text(
                                    "Status: ${if (state.tmdb.hasApiKey) "Configured (encrypted with DPAPI on Windows)" else "Not configured — enter your TMDB v3 API key or set TMDB_API_KEY env var."}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (state.tmdb.hasApiKey) CinovaColors.OrangeSecondary else CinovaColors.TextSecondary,
                                )
                                androidx.compose.material3.OutlinedTextField(
                                    value = apiKeyInput,
                                    onValueChange = { apiKeyInput = it },
                                    label = { Text("TMDB v3 API key") },
                                    singleLine = true,
                                    visualTransformation = if (showKey) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    androidx.compose.material3.Button(
                                        onClick = { state.tmdb.saveAndTestKey(apiKeyInput); apiKeyInput = "" },
                                        enabled = apiKeyInput.isNotBlank() && !state.tmdb.isLoading,
                                    ) { Text("Save & Test") }
                                    androidx.compose.material3.OutlinedButton(onClick = { showKey = !showKey }) {
                                        Text(if (showKey) "Hide" else "Show")
                                    }
                                    if (state.tmdb.hasApiKey) {
                                        androidx.compose.material3.OutlinedButton(onClick = { state.tmdb.removeKey() }) {
                                            Text("Remove Key")
                                        }
                                    }
                                }
                                state.tmdb.errorMessage?.let { Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall) }
                                state.tmdb.statusMessage?.let { Text(it, color = CinovaColors.OrangeSecondary, style = MaterialTheme.typography.bodySmall) }
                            }
                        }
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
                    item("player_prefs") {
                        val prefs = state.uiPrefs
                        GlassPanel(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Player Preferences", style = MaterialTheme.typography.titleMedium, color = CinovaColors.TextPrimary)
                                Text("Default Playback Speed: ${prefs.defaultPlaybackSpeed}x", style = MaterialTheme.typography.bodySmall, color = CinovaColors.TextSecondary)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0), key = { it }) { sp ->
                                        FilterChip(
                                            selected = prefs.defaultPlaybackSpeed == sp,
                                            onClick = { prefs.updateDefaultPlaybackSpeed(sp) },
                                            label = { Text("${sp}x") },
                                        )
                                    }
                                }
                                Text("Subtitle Font Size: ${prefs.subtitleFontSize}", style = MaterialTheme.typography.bodySmall, color = CinovaColors.TextSecondary)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(selected = false, onClick = { prefs.updateSubtitleFontSize(prefs.subtitleFontSize - 4) }, label = { Text("Smaller") })
                                    FilterChip(selected = false, onClick = { prefs.updateSubtitleFontSize(44) }, label = { Text("Reset (44)") })
                                    FilterChip(selected = false, onClick = { prefs.updateSubtitleFontSize(prefs.subtitleFontSize + 4) }, label = { Text("Larger") })
                                }
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Show Next Episode prompt", style = MaterialTheme.typography.bodyMedium, color = CinovaColors.TextPrimary)
                                        Text("Offer the next episode banner when a TV episode ends", style = MaterialTheme.typography.bodySmall, color = CinovaColors.TextSecondary)
                                    }
                                    Switch(
                                        checked = prefs.showNextEpisodePrompt,
                                        onCheckedChange = prefs::updateShowNextEpisodePrompt,
                                        colors = SwitchDefaults.colors(checkedThumbColor = CinovaColors.OrangePrimary),
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Autoplay next episode", style = MaterialTheme.typography.bodyMedium, color = CinovaColors.TextPrimary)
                                        Text("Automatically open next episode on completion (off by default)", style = MaterialTheme.typography.bodySmall, color = CinovaColors.TextSecondary)
                                    }
                                    Switch(
                                        checked = prefs.autoplayNextEpisode,
                                        onCheckedChange = prefs::updateAutoplayNextEpisode,
                                        colors = SwitchDefaults.colors(checkedThumbColor = CinovaColors.OrangePrimary),
                                    )
                                }
                            }
                        }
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
                    item("downloads_concurrency") {
                        val prefs = state.uiPrefs
                        GlassPanel(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Max Simultaneous Downloads: ${prefs.maxConcurrentDownloads}", style = MaterialTheme.typography.titleMedium, color = CinovaColors.TextPrimary)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(1, 2, 3, 4).forEach { n ->
                                        FilterChip(
                                            selected = prefs.maxConcurrentDownloads == n,
                                            onClick = {
                                                prefs.updateMaxConcurrentDownloads(n)
                                                state.downloads?.updateMaxConcurrent(n)
                                            },
                                            label = { Text("$n") },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    item("backup_restore") {
                        var backupStatus by remember { mutableStateOf<String?>(null) }
                        var pendingRestoreFile by remember { mutableStateOf<File?>(null) }
                        var pendingValidation by remember { mutableStateOf<com.shintopc.cinova.backup.BackupValidation?>(null) }
                        var restoreSettings by remember { mutableStateOf(true) }
                        var restoreProfiles by remember { mutableStateOf(false) }
                        var restoreRepos by remember { mutableStateOf(false) }
                        val backupMgr = remember { com.shintopc.cinova.backup.DesktopBackupManager(DesktopStorage.logger) }

                        GlassPanel(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Backup & Restore", style = MaterialTheme.typography.titleMedium, color = CinovaColors.TextPrimary)
                                Text(
                                    "Versioned JSON backup excludes API keys, passwords, cookies, and downloaded media. Restoring never silently enables disabled ecosystems.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CinovaColors.TextSecondary,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = false,
                                        onClick = {
                                            val chooser = javax.swing.JFileChooser().apply {
                                                dialogTitle = "Export CINOVA Backup"
                                                selectedFile = File(resolvedPaths.dataDir, "cinova_backup.json")
                                                fileFilter = javax.swing.filechooser.FileNameExtensionFilter("JSON Backup", "json")
                                            }
                                            if (chooser.showSaveDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
                                                val dest = chooser.selectedFile.let { if (it.name.endsWith(".json", true)) it else File(it.parentFile, "${it.name}.json") }
                                                val payload = com.shintopc.cinova.backup.BackupPayload(
                                                    settings = mapOf(
                                                        "sidebar_collapsed" to state.uiPrefs.sidebarCollapsed.toString(),
                                                        "animations_enabled" to state.uiPrefs.animationsEnabled.toString(),
                                                        "compact_density" to state.uiPrefs.compactDensity.toString(),
                                                        "default_route" to state.uiPrefs.defaultRoute.name,
                                                        "player_default_speed" to state.uiPrefs.defaultPlaybackSpeed.toString(),
                                                        "player_sub_font_size" to state.uiPrefs.subtitleFontSize.toString(),
                                                        "downloads_max_concurrent" to state.uiPrefs.maxConcurrentDownloads.toString(),
                                                    ),
                                                    ecosystemStatesReadOnly = EcosystemId.entries.associate {
                                                        it.name to state.ecosystemAccess.isEnabled(it)
                                                    },
                                                )
                                                backupMgr.exportToFile(dest, payload)
                                                    .onSuccess { backupStatus = "Exported backup (v${it.version}, ${it.settingsCount} settings) to ${dest.name}." }
                                                    .onFailure { backupStatus = "Export failed: ${it.message}" }
                                            }
                                        },
                                        label = { Text("Export Backup…") },
                                    )
                                    FilterChip(
                                        selected = false,
                                        onClick = {
                                            val chooser = javax.swing.JFileChooser().apply {
                                                dialogTitle = "Open CINOVA Backup"
                                                fileFilter = javax.swing.filechooser.FileNameExtensionFilter("JSON Backup", "json")
                                            }
                                            if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
                                                val chosen = chooser.selectedFile
                                                val v = backupMgr.inspectFile(chosen)
                                                if (v.valid) {
                                                    pendingRestoreFile = chosen
                                                    pendingValidation = v
                                                    restoreSettings = v.settingsCount > 0
                                                    restoreProfiles = v.hasProfiles
                                                    restoreRepos = v.hasRepositories
                                                    backupStatus = "Inspected ${chosen.name} (v${v.version}, ${v.settingsCount} settings)."
                                                } else {
                                                    backupStatus = v.error ?: "Invalid backup file."
                                                }
                                            }
                                        },
                                        label = { Text("Open & Restore…") },
                                    )
                                    FilterChip(
                                        selected = false,
                                        onClick = {
                                            state.orchestrator.clearCache()
                                            backupStatus = "Cleared temporary provider search cache."
                                        },
                                        label = { Text("Clear Provider Cache") },
                                    )
                                }
                                backupStatus?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = CinovaColors.OrangeSecondary)
                                }
                            }
                        }

                        val fileToRestore = pendingRestoreFile
                        val valInfo = pendingValidation
                        if (fileToRestore != null && valInfo != null) {
                            androidx.compose.material3.AlertDialog(
                                onDismissRequest = { pendingRestoreFile = null; pendingValidation = null },
                                containerColor = CinovaColors.SurfaceElevated,
                                title = { Text("Restore Backup v${valInfo.version}", color = CinovaColors.TextPrimary) },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            "${fileToRestore.name} · Secrets excluded · Disabled ecosystems remain disabled.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = CinovaColors.TextSecondary,
                                        )
                                        if (valInfo.settingsCount > 0) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                androidx.compose.material3.Checkbox(checked = restoreSettings, onCheckedChange = { restoreSettings = it })
                                                Text("Application Settings (${valInfo.settingsCount})", color = CinovaColors.TextPrimary)
                                            }
                                        }
                                        if (valInfo.hasProfiles) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                androidx.compose.material3.Checkbox(checked = restoreProfiles, onCheckedChange = { restoreProfiles = it })
                                                Text("Profiles", color = CinovaColors.TextPrimary)
                                            }
                                        }
                                        if (valInfo.hasRepositories) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                androidx.compose.material3.Checkbox(checked = restoreRepos, onCheckedChange = { restoreRepos = it })
                                                Text("Repository Configuration", color = CinovaColors.TextPrimary)
                                            }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            androidx.compose.material3.TextButton(onClick = {
                                                restoreSettings = valInfo.settingsCount > 0
                                                restoreProfiles = valInfo.hasProfiles
                                                restoreRepos = valInfo.hasRepositories
                                            }) { Text("Select All") }
                                            androidx.compose.material3.TextButton(onClick = {
                                                restoreSettings = false; restoreProfiles = false; restoreRepos = false
                                            }) { Text("Deselect All") }
                                        }
                                    }
                                },
                                confirmButton = {
                                    androidx.compose.material3.Button(
                                        onClick = {
                                            val res = backupMgr.restoreFromFile(
                                                fileToRestore,
                                                com.shintopc.cinova.backup.RestoreSelection(restoreSettings, restoreProfiles, restoreRepos),
                                            )
                                            if (res.success) {
                                                res.appliedSettings["sidebar_collapsed"]?.toBooleanStrictOrNull()?.let(state.uiPrefs::updateSidebarCollapsed)
                                                res.appliedSettings["animations_enabled"]?.toBooleanStrictOrNull()?.let(state.uiPrefs::updateAnimationsEnabled)
                                                res.appliedSettings["compact_density"]?.toBooleanStrictOrNull()?.let(state.uiPrefs::updateCompactDensity)
                                                res.appliedSettings["default_route"]?.let { name ->
                                                    DesktopRoute.entries.firstOrNull { it.name == name }?.let(state.uiPrefs::updateDefaultRoute)
                                                }
                                                res.appliedSettings["player_default_speed"]?.toDoubleOrNull()?.let(state.uiPrefs::updateDefaultPlaybackSpeed)
                                                res.appliedSettings["player_sub_font_size"]?.toIntOrNull()?.let(state.uiPrefs::updateSubtitleFontSize)
                                                res.appliedSettings["downloads_max_concurrent"]?.toIntOrNull()?.let { n ->
                                                    state.uiPrefs.updateMaxConcurrentDownloads(n)
                                                    state.downloads?.updateMaxConcurrent(n)
                                                }
                                                backupStatus = "Restored ${res.appliedSettings.size} setting(s). Disabled ecosystems remained disabled."
                                            } else {
                                                backupStatus = res.error ?: "Restore failed."
                                            }
                                            pendingRestoreFile = null
                                            pendingValidation = null
                                        },
                                    ) { Text("Restore Selected") }
                                },
                                dismissButton = {
                                    androidx.compose.material3.TextButton(onClick = { pendingRestoreFile = null; pendingValidation = null }) {
                                        Text("Cancel")
                                    }
                                },
                            )
                        }
                    }
                }

                SettingsCategory.SHORTCUTS -> {
                    item("shortcuts_actions") {
                        var confirmReset by remember { mutableStateOf(false) }
                        var statusMsg by remember { mutableStateOf<String?>(null) }
                        GlassPanel(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Keyboard Shortcuts", style = MaterialTheme.typography.titleMedium, color = CinovaColors.TextPrimary)
                                        Text("Click Edit to reassign any binding with conflict detection.", style = MaterialTheme.typography.bodySmall, color = CinovaColors.TextSecondary)
                                    }
                                    FilterChip(
                                        selected = false,
                                        onClick = { confirmReset = true },
                                        label = { Text("Restore Defaults") },
                                    )
                                }
                                statusMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = CinovaColors.OrangeSecondary) }
                            }
                        }
                        if (confirmReset) {
                            androidx.compose.material3.AlertDialog(
                                onDismissRequest = { confirmReset = false },
                                containerColor = CinovaColors.SurfaceElevated,
                                title = { Text("Restore default shortcuts?", color = CinovaColors.TextPrimary) },
                                text = { Text("All custom keyboard bindings will reset to CINOVA defaults.", style = MaterialTheme.typography.bodySmall, color = CinovaColors.TextSecondary) },
                                confirmButton = {
                                    androidx.compose.material3.Button(onClick = {
                                        state.shortcuts.restoreDefaults()
                                        confirmReset = false
                                        statusMsg = "Restored default keyboard shortcuts."
                                    }) { Text("Restore") }
                                },
                                dismissButton = {
                                    androidx.compose.material3.TextButton(onClick = { confirmReset = false }) { Text("Cancel") }
                                },
                            )
                        }
                    }
                    items(com.shintopc.cinova.desktop.state.DesktopShortcutsController.DEFAULTS, key = { it.id }) { binding ->
                        var editing by remember { mutableStateOf(false) }
                        var draftKey by remember { mutableStateOf("") }
                        var errMsg by remember { mutableStateOf<String?>(null) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(CinovaColors.Surface)
                                .border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(binding.label, style = MaterialTheme.typography.bodyMedium, color = CinovaColors.TextPrimary)
                                Text(binding.category, style = MaterialTheme.typography.labelSmall, color = CinovaColors.TextTertiary)
                            }
                            Text(
                                text = state.shortcuts.keyFor(binding.id),
                                style = MaterialTheme.typography.labelMedium,
                                color = CinovaColors.OrangeSecondary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            FilterChip(
                                selected = false,
                                onClick = {
                                    draftKey = state.shortcuts.keyFor(binding.id)
                                    errMsg = null
                                    editing = true
                                },
                                label = { Text("Edit") },
                            )
                        }
                        if (editing) {
                            androidx.compose.material3.AlertDialog(
                                onDismissRequest = { editing = false },
                                containerColor = CinovaColors.SurfaceElevated,
                                title = { Text("Edit \"${binding.label}\"", color = CinovaColors.TextPrimary) },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("Enter or type the key combination (e.g. Ctrl+Shift+S, Alt+1, Space).", style = MaterialTheme.typography.bodySmall, color = CinovaColors.TextSecondary)
                                        androidx.compose.material3.OutlinedTextField(
                                            value = draftKey,
                                            onValueChange = { draftKey = it; errMsg = null },
                                            label = { Text("Key combination") },
                                            singleLine = true,
                                        )
                                        errMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFFFF6B6B)) }
                                    }
                                },
                                confirmButton = {
                                    androidx.compose.material3.Button(onClick = {
                                        val err = state.shortcuts.reassign(binding.id, draftKey)
                                        if (err != null) errMsg = err else editing = false
                                    }) { Text("Save") }
                                },
                                dismissButton = {
                                    androidx.compose.material3.TextButton(onClick = { editing = false }) { Text("Cancel") }
                                },
                            )
                        }
                    }
                }

                SettingsCategory.DEVELOPER -> {
                    item("dev_mode_header") {
                        GlassPanel(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Developer Options", style = MaterialTheme.typography.titleMedium, color = CinovaColors.TextPrimary)
                                    Text(
                                        "Enabled: ${state.ecosystemAccess.enabledCount()} · Disabled: ${state.ecosystemAccess.disabledCount()} (all ecosystems default to DISABLED)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = CinovaColors.TextSecondary,
                                    )
                                }
                                androidx.compose.material3.OutlinedButton(
                                    onClick = {
                                        state.ecosystemAccess.disableDeveloperOptions()
                                        selectedCategory = SettingsCategory.ABOUT
                                    },
                                ) { Text("Disable Developer Options") }
                            }
                        }
                    }
                    item("ecosystem_access_control") {
                        GlassPanel(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Ecosystem & Extension Control", style = MaterialTheme.typography.titleMedium, color = CinovaColors.TextPrimary)
                                Text(
                                    "No external ecosystem exposes content until explicitly enabled here. Disabling keeps credentials, configs, and downloaded media intact.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CinovaColors.TextSecondary,
                                )
                                EcosystemId.entries.forEach { ecoId ->
                                    val enabled = state.ecosystemAccess.isEnabled(ecoId)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(CinovaColors.SurfaceElevated)
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = ecoId.displayName,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = CinovaColors.TextPrimary,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = "${if (enabled) "ENABLED" else "DISABLED"} · ${ecoId.description}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (enabled) CinovaColors.OrangeSecondary else CinovaColors.TextTertiary,
                                            )
                                        }
                                        Switch(
                                            checked = enabled,
                                            onCheckedChange = { state.ecosystemAccess.setEnabled(ecoId, it) },
                                            colors = SwitchDefaults.colors(checkedThumbColor = CinovaColors.OrangePrimary),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    item("runtime_diagnostics") {
                        SettingsCard(
                            title = "Runtime & Environment Diagnostics",
                            detail = "App: CINOVA Desktop 1.0.0 (build 2026.12)\n" +
                                "OS: ${System.getProperty("os.name")} ${System.getProperty("os.version")} (${System.getProperty("os.arch")})\n" +
                                "Java: ${System.getProperty("java.version")} (${System.getProperty("java.vendor")})\n" +
                                "Ecosystems: ${state.ecosystemAccess.enabledCount()} enabled / ${state.ecosystemAccess.disabledCount()} disabled",
                        )
                    }
                    item("js_runtime") {
                        val diag = state.jsRuntime.diagnostics()
                        SettingsCard(
                            title = "GraalJS Runtime Diagnostics",
                            detail = "Engine: ${diag["engine"]} · Initialized: ${diag["initialized"]}\n" +
                                "Calls: ${diag["totalCalls"]} · Errors: ${diag["totalErrors"]} · Blocked SSRF/Cap Requests: ${diag["blockedRequests"]}",
                        )
                    }
                    item("security_status") {
                        SettingsCard(
                            title = "Security & Credential Protection",
                            detail = "Windows DPAPI: ${if (WindowsDpapiSecretBox.isDpapiAvailable) "Active" else "Unavailable on non-Windows host"}\n" +
                                "SSRF / DNS-Rebinding Guard: Active (PublicOnly.dns) · JS Sandbox: HostAccess.NONE, IOAccess.NONE",
                        )
                    }
                    item("ecosystem_switches") {
                        val toggleable = listOf(
                            CinovaEcosystem.STREMIO,
                            CinovaEcosystem.NUVIO,
                            CinovaEcosystem.VEGA,
                            CinovaEcosystem.ZANGETSU,
                            CinovaEcosystem.SKYSTREAM,
                            CinovaEcosystem.IPTV,
                            CinovaEcosystem.SMB,
                        )
                        GlassPanel(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Ecosystem Kill Switches", style = MaterialTheme.typography.titleMedium, color = CinovaColors.TextPrimary)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(toggleable, key = { it.name }) { eco ->
                                        var enabled by remember(eco) { mutableStateOf(state.orchestrator.isEcosystemEnabled(eco)) }
                                        FilterChip(
                                            selected = enabled,
                                            onClick = {
                                                enabled = !enabled
                                                state.orchestrator.setEcosystemEnabled(eco, enabled)
                                            },
                                            label = { Text(eco.label) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = CinovaColors.OrangePrimary.copy(alpha = 0.22f),
                                                selectedLabelColor = CinovaColors.OrangeSecondary,
                                                labelColor = CinovaColors.TextTertiary,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    item("dex_boundary") {
                        SettingsCard(
                            title = "DEX Binary Compatibility Notice",
                            detail = "Original Android .cs3 (CloudStream), .hiki (Hikari), and .apk (Aniyomi/Mihon) binaries are NOT executable on standard Windows JDK 21. " +
                                "Mangayomi is excluded. Use Stremio, IPTV, SMB, Nuvio, Vega, Zangetsu, and SkyStream natively on Windows.",
                        )
                    }
                    item("download_diagnostics") {
                        val d = state.downloads?.diagnostics()
                        SettingsCard(
                            title = "Download Manager Diagnostics",
                            detail = if (d == null) {
                                "Download Manager not initialized."
                            } else {
                                "Active: ${d.activeCount} · Queued: ${d.queuedCount} · Paused: ${d.pausedCount} · Completed: ${d.completedCount} · Failed: ${d.failedCount}\n" +
                                    "Max Concurrent: ${d.maxConcurrent} · Storage: ${d.storagePath}\n" +
                                    "Supported: Direct HTTP/HTTPS (Range resume). Torrent native engine & encrypted HLS are NOT bundled."
                            },
                        )
                    }
                    item("provider_diagnostics") {
                        var diagRefresh by remember { mutableStateOf(0) }
                        var diagMessage by remember { mutableStateOf<String?>(null) }
                        val diags = remember(diagRefresh) { state.orchestrator.diagnostics() }
                        GlassPanel(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "Registered Providers (${diags.size})",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = CinovaColors.TextPrimary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    FilterChip(
                                        selected = false,
                                        onClick = {
                                            state.orchestrator.clearCache()
                                            state.orchestrator.clearErrors()
                                            diagRefresh++
                                            diagMessage = "Cleared search cache and provider error log."
                                        },
                                        label = { Text("Clear Cache") },
                                    )
                                    FilterChip(
                                        selected = false,
                                        onClick = { diagRefresh++ },
                                        label = { Text("Refresh") },
                                    )
                                }
                                diagMessage?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = CinovaColors.OrangeSecondary)
                                }
                                if (diags.isEmpty()) {
                                    Text(
                                        text = "No streaming providers registered yet. Install a Stremio addon or JS ecosystem plugin in Addons & Cast (Ctrl+9).",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = CinovaColors.TextSecondary,
                                    )
                                } else {
                                    diags.forEach { d ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(CinovaColors.SurfaceElevated)
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    text = "${d.name} (${d.ecosystem.label})",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = CinovaColors.TextPrimary,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                                val caps = buildList {
                                                    if (d.capabilities.supportsSearch) add("Search")
                                                    if (d.capabilities.supportsStreams) add("Streams")
                                                    if (d.capabilities.supportsCatalog) add("Catalog")
                                                }.joinToString("/")
                                                val meta = listOfNotNull(
                                                    d.status.name,
                                                    caps.ifBlank { null },
                                                    d.lastLatencyMs?.let { "${it}ms" },
                                                    "calls=${d.searchCount}",
                                                    if (d.errorCount > 0) "errs=${d.errorCount}" else null,
                                                ).joinToString(" · ")
                                                Text(meta, style = MaterialTheme.typography.labelSmall, color = CinovaColors.TextSecondary)
                                                d.lastError?.let { err ->
                                                    Text(err, style = MaterialTheme.typography.labelSmall, color = Color(0xFFFF6B6B), maxLines = 1)
                                                }
                                            }
                                            Switch(
                                                checked = d.enabled,
                                                onCheckedChange = { enabled ->
                                                    state.orchestrator.setSourceEnabled(d.sourceId, enabled)
                                                    diagRefresh++
                                                },
                                                colors = SwitchDefaults.colors(checkedThumbColor = CinovaColors.OrangePrimary),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                SettingsCategory.ABOUT -> {
                    item("about") {
                        GlassPanel(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("CINOVA Windows Desktop", style = MaterialTheme.typography.titleMedium, color = CinovaColors.TextPrimary)
                                Text(
                                    text = "Version 1.0.0 (build 2026.12)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CinovaColors.OrangeSecondary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            val unlocked = state.ecosystemAccess.registerVersionTap()
                                            if (unlocked) selectedCategory = SettingsCategory.DEVELOPER
                                        }
                                        .padding(vertical = 2.dp),
                                )
                                Text(
                                    text = "Built with Kotlin, Compose Multiplatform Desktop, Shared Core & libmpv.\n" +
                                        "Third-party libraries: OkHttp, GraalJS, Jsoup, JNA, smbj, NanoHTTPD.\n" +
                                        "Licensed under GNU GPL v3.0 · Developed by Shinto PC.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CinovaColors.TextSecondary,
                                )
                                state.ecosystemAccess.unlockMessage?.let { msg ->
                                    Text(msg, style = MaterialTheme.typography.labelSmall, color = CinovaColors.OrangeSecondary)
                                }
                            }
                        }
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
