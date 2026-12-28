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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaSourceStatus
import com.shintopc.cinova.sources.repository.CandidateCompatibility
import com.shintopc.cinova.sources.repository.InstalledPluginRecord
import com.shintopc.cinova.sources.repository.RemotePluginEntry
import com.shintopc.cinova.sources.repository.RepositoryRecord
import com.shintopc.cinova.sources.repository.SmartInstallerCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class RepoSection(val label: String) {
    INSTALLED("Installed"),
    AVAILABLE("Available"),
    REPOSITORIES("Repositories"),
    DISABLED("Disabled"),
    FAILED("Failed"),
    REVIEW_REQUIRED("Review Required"),
}

@Composable
fun DesktopRepositoriesPanel(state: DesktopAppState) {
    val manager = state.repositoryManager
    val synchronizer = state.repoSynchronizer
    val scope = rememberCoroutineScope()

    var section by remember { mutableStateOf(RepoSection.REPOSITORIES) }
    var repos by remember { mutableStateOf<List<RepositoryRecord>>(emptyList()) }
    var plugins by remember { mutableStateOf<List<InstalledPluginRecord>>(emptyList()) }
    var available by remember { mutableStateOf<List<RemotePluginEntry>>(emptyList()) }
    var availableFilter by remember { mutableStateOf("") }
    var repoUrl by remember { mutableStateOf("") }
    var repoName by remember { mutableStateOf("") }
    var selectedEco by remember { mutableStateOf(CinovaEcosystem.NUVIO) }
    var isSyncing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun reload() {
        val mgr = manager ?: return
        repos = mgr.listRepositories()
        plugins = mgr.listPlugins()
        available = synchronizer?.availablePlugins().orEmpty()
    }

    fun refreshAllRepos() {
        val sync = synchronizer ?: return
        if (isSyncing) return
        scope.launch {
            isSyncing = true
            error = null
            message = "Synchronizing repositories…"
            val results = withContext(Dispatchers.IO) {
                sync.refreshAll(
                    repositories = repos,
                    isEcosystemEnabled = { eco -> state.ecosystemAccess.isCinovaEcosystemEnabled(eco) },
                )
            }
            val report = state.syncInstalledPlugins()
            reload()
            val ok = results.count { it.success }
            val fail = results.count { !it.success }
            val found = results.sumOf { it.plugins.size }
            message = buildString {
                if (results.isEmpty()) {
                    append("No repositories configured yet. Add an HTTPS repository URL under Repositories.")
                } else {
                    append("Refreshed $ok/${results.size} repo(s) · $found extension(s) discovered")
                    if (fail > 0) append(" · $fail failed")
                }
                if (report != null) {
                    append(" · Loaded ${report.loadedIds.size} installed plugin(s)")
                }
            }
            if (fail > 0) {
                error = results.filter { !it.success }.joinToString(" · ") { "${it.repoName}: ${it.error ?: "Failed"}" }
            }
            isSyncing = false
        }
    }

    LaunchedEffect(manager) {
        reload()
        if (repos.isNotEmpty() && available.isEmpty()) {
            section = RepoSection.REPOSITORIES
        } else if (plugins.isNotEmpty()) {
            section = RepoSection.INSTALLED
        }
    }

    if (manager == null || synchronizer == null) {
        GlassPanel(Modifier.fillMaxWidth()) {
            Text("Desktop storage is not initialized.", color = CinovaColors.TextSecondary)
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                items(RepoSection.entries, key = { it.name }) { s ->
                    val count = when (s) {
                        RepoSection.INSTALLED -> plugins.count { it.enabled && it.status == CinovaSourceStatus.READY }
                        RepoSection.AVAILABLE -> available.size
                        RepoSection.REPOSITORIES -> repos.size
                        RepoSection.DISABLED -> plugins.count { !it.enabled || it.status == CinovaSourceStatus.DISABLED }
                        RepoSection.FAILED -> plugins.count { it.status == CinovaSourceStatus.ERROR } + (state.lastPluginReport?.failed?.size ?: 0)
                        RepoSection.REVIEW_REQUIRED -> plugins.count { it.status == CinovaSourceStatus.REVIEW_REQUIRED }
                    }
                    FilterChip(
                        selected = section == s,
                        onClick = { section = s },
                        label = { Text(if (count > 0) "${s.label} ($count)" else s.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CinovaColors.OrangePrimary.copy(alpha = 0.22f),
                            selectedLabelColor = CinovaColors.OrangeSecondary,
                            labelColor = CinovaColors.TextSecondary,
                        ),
                    )
                }
            }
            OutlinedButton(
                enabled = !isSyncing,
                onClick = ::refreshAllRepos,
            ) {
                Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (isSyncing) "Syncing…" else "Refresh All")
            }
        }

        if (isSyncing) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = CinovaColors.OrangePrimary)
        }

        error?.let { Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall) }
        message?.let { Text(it, color = CinovaColors.OrangeSecondary, style = MaterialTheme.typography.bodySmall) }

        val failedMap = state.lastPluginReport?.failed.orEmpty()
        val installedKeys = remember(plugins) { plugins.map { it.key }.toSet() }

        when (section) {
            RepoSection.REPOSITORIES -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = repoUrl, onValueChange = { repoUrl = it; error = null },
                        label = { Text("HTTPS repository manifest URL") }, singleLine = true,
                        modifier = Modifier.weight(2f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CinovaColors.OrangePrimary,
                            unfocusedBorderColor = CinovaColors.GlassBorder,
                            focusedTextColor = CinovaColors.TextPrimary,
                            unfocusedTextColor = CinovaColors.TextPrimary,
                        ),
                    )
                    OutlinedTextField(
                        value = repoName, onValueChange = { repoName = it },
                        label = { Text("Name (optional)") }, singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CinovaColors.OrangePrimary,
                            unfocusedBorderColor = CinovaColors.GlassBorder,
                            focusedTextColor = CinovaColors.TextPrimary,
                            unfocusedTextColor = CinovaColors.TextPrimary,
                        ),
                    )
                    GlassButton(
                        onClick = {
                            runCatching { manager.addRepository(repoUrl, repoName, selectedEco) }
                                .onSuccess { added ->
                                    repoUrl = ""; repoName = ""; error = null
                                    reload()
                                    if (state.ecosystemAccess.isCinovaEcosystemEnabled(added.ecosystem)) {
                                        scope.launch {
                                            isSyncing = true
                                            message = "Fetching ${added.name}…"
                                            val res = withContext(Dispatchers.IO) { synchronizer.refreshRepository(added) }
                                            reload()
                                            if (res.success) {
                                                message = "Synced ${res.repoName}: ${res.plugins.size} extension(s) available."
                                                if (res.plugins.isNotEmpty()) section = RepoSection.AVAILABLE
                                            } else {
                                                error = res.error ?: "Failed to sync repository."
                                                message = null
                                            }
                                            isSyncing = false
                                        }
                                    } else {
                                        message = "Added ${added.name}. Enable ${added.ecosystem.label} in Settings → Developer Options to sync it."
                                    }
                                }
                                .onFailure { error = it.message ?: "Invalid repository URL" }
                        },
                        primary = true,
                        enabled = repoUrl.isNotBlank() && !isSyncing,
                    ) {
                        Icon(Icons.Default.Add, null, tint = Color(0xFF0C0D10), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add & Sync", color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold)
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val ecos = listOf(CinovaEcosystem.NUVIO, CinovaEcosystem.VEGA, CinovaEcosystem.ZANGETSU, CinovaEcosystem.SKYSTREAM, CinovaEcosystem.STREMIO)
                    items(ecos, key = { it.name }) { eco ->
                        FilterChip(
                            selected = selectedEco == eco,
                            onClick = { selectedEco = eco },
                            label = { Text(eco.label) },
                        )
                    }
                }
                if (repos.isEmpty()) {
                    GlassPanel(Modifier.fillMaxWidth()) {
                        Text(
                            "No repositories added yet. Paste an HTTPS manifest URL (Nuvio, Vega, Zangetsu, or SkyStream) and click Add & Sync.",
                            color = CinovaColors.TextSecondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                        items(repos, key = { it.url }) { r ->
                            val syncStatus = synchronizer.syncStatusFor(r.url)
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .background(CinovaColors.Surface).border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(10.dp))
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.name, color = CinovaColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${r.ecosystem.label} · ${r.url}",
                                        color = CinovaColors.TextSecondary,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    when {
                                        syncStatus == null -> Text("Not synced yet.", color = CinovaColors.TextTertiary, style = MaterialTheme.typography.labelSmall)
                                        syncStatus.success -> Text("Synced · ${syncStatus.plugins.size} extension(s)", color = CinovaColors.OrangeSecondary, style = MaterialTheme.typography.labelSmall)
                                        else -> Text(syncStatus.error ?: "Sync failed", color = Color(0xFFFF6B6B), style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                OutlinedButton(
                                    enabled = !isSyncing,
                                    onClick = {
                                        if (!state.ecosystemAccess.isCinovaEcosystemEnabled(r.ecosystem)) {
                                            error = "${r.ecosystem.label} is disabled in Developer Options."
                                            return@OutlinedButton
                                        }
                                        scope.launch {
                                            isSyncing = true
                                            error = null
                                            val res = withContext(Dispatchers.IO) { synchronizer.refreshRepository(r) }
                                            reload()
                                            if (res.success) message = "Synced ${res.repoName}: ${res.plugins.size} extension(s)."
                                            else error = res.error ?: "Sync failed."
                                            isSyncing = false
                                        }
                                    },
                                ) {
                                    Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Refresh")
                                }
                                IconButton(onClick = {
                                    manager.removeRepository(r.url)
                                    synchronizer.removeCachedRepo(r.url)
                                    reload()
                                }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remove", tint = CinovaColors.TextSecondary)
                                }
                            }
                        }
                    }
                }
            }

            RepoSection.AVAILABLE -> {
                OutlinedTextField(
                    value = availableFilter,
                    onValueChange = { availableFilter = it },
                    label = { Text("Filter available extensions…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CinovaColors.OrangePrimary,
                        unfocusedBorderColor = CinovaColors.GlassBorder,
                        focusedTextColor = CinovaColors.TextPrimary,
                        unfocusedTextColor = CinovaColors.TextPrimary,
                    ),
                )
                val q = availableFilter.trim().lowercase()
                val shown = if (q.isEmpty()) available else available.filter {
                    it.name.lowercase().contains(q) ||
                        it.ecosystem?.label?.lowercase()?.contains(q) == true ||
                        it.language?.lowercase()?.contains(q) == true
                }
                if (shown.isEmpty()) {
                    GlassPanel(Modifier.fillMaxWidth()) {
                        Text(
                            text = if (repos.isEmpty()) {
                                "No repositories configured yet. Add an HTTPS repository under Repositories."
                            } else if (available.isEmpty()) {
                                "No cached extensions yet. Click Refresh All to fetch repository manifests."
                            } else {
                                "No extensions match \"$availableFilter\"."
                            },
                            color = CinovaColors.TextSecondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                        items(shown, key = { it.key }) { entry ->
                            val compat = SmartInstallerCore.classify(entry.toInstallerCandidate(), installedKeys)
                            val compatLabel = when (compat) {
                                CandidateCompatibility.COMPATIBLE -> "Compatible"
                                CandidateCompatibility.ALREADY_INSTALLED -> "Installed"
                                CandidateCompatibility.UNSUPPORTED_BINARY -> "Android-only (Unsupported)"
                                CandidateCompatibility.REVIEW_REQUIRED -> "Review Required"
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .background(CinovaColors.Surface).border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(10.dp))
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("${entry.name} v${entry.version}", color = CinovaColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        listOfNotNull(
                                            entry.ecosystem?.label ?: "Unknown",
                                            entry.language?.takeIf { it.isNotBlank() },
                                            compatLabel,
                                        ).joinToString(" · "),
                                        color = if (compat == CandidateCompatibility.UNSUPPORTED_BINARY) Color(0xFFFF6B6B) else CinovaColors.TextSecondary,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                if (compat == CandidateCompatibility.COMPATIBLE) {
                                    GlassButton(
                                        enabled = !isSyncing,
                                        primary = true,
                                        onClick = {
                                            scope.launch {
                                                isSyncing = true
                                                error = null
                                                val res = withContext(Dispatchers.IO) { synchronizer.installExtension(entry) }
                                                res.onSuccess { rec ->
                                                    reload()
                                                    message = "Installed ${rec.name} (disabled by default — enable it under Disabled)."
                                                }.onFailure { err ->
                                                    error = "Install failed for ${entry.name}: ${err.message}"
                                                }
                                                isSyncing = false
                                            }
                                        },
                                    ) {
                                        Icon(Icons.Default.Download, null, tint = Color(0xFF0C0D10), modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Install", color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            else -> {
                val filtered = when (section) {
                    RepoSection.INSTALLED -> plugins.filter { it.enabled && it.status == CinovaSourceStatus.READY }
                    RepoSection.DISABLED -> plugins.filter { !it.enabled || it.status == CinovaSourceStatus.DISABLED }
                    RepoSection.FAILED -> plugins.filter { it.key in failedMap || it.status == CinovaSourceStatus.ERROR }
                    RepoSection.REVIEW_REQUIRED -> plugins.filter { it.status == CinovaSourceStatus.REVIEW_REQUIRED }
                    else -> emptyList()
                }
                if (filtered.isEmpty()) {
                    GlassPanel(Modifier.fillMaxWidth()) {
                        Text("No plugins in ${section.label}.", color = CinovaColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                        items(filtered, key = { it.key }) { p ->
                            val failReason = failedMap[p.key] ?: p.lastError
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .background(CinovaColors.Surface).border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(10.dp))
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("${p.name} v${p.version}", color = CinovaColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${p.ecosystem.label} · ${p.status.name} · Perms: ${p.permissions.joinToString(", ")}",
                                        color = CinovaColors.TextSecondary,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    if (!failReason.isNullOrBlank()) {
                                        Text(failReason, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                Switch(
                                    checked = p.enabled,
                                    onCheckedChange = { on ->
                                        manager.setPluginEnabled(p.key, on)
                                        state.syncInstalledPlugins()
                                        if (p.ecosystem in setOf(CinovaEcosystem.VEGA, CinovaEcosystem.ZANGETSU)) {
                                            state.discovery.loadHomeFeeds(force = true)
                                        }
                                        reload()
                                    },
                                )
                                IconButton(
                                    onClick = {
                                        manager.uninstallPlugin(p.key)
                                        state.syncInstalledPlugins()
                                        reload()
                                    },
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Uninstall", tint = CinovaColors.TextSecondary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
