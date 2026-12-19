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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shintopc.cinova.desktop.components.GlassButton
import com.shintopc.cinova.desktop.components.GlassPanel
import com.shintopc.cinova.desktop.state.DesktopAppState
import com.shintopc.cinova.desktop.theme.CinovaColors
import com.shintopc.cinova.sources.model.CinovaEcosystem
import com.shintopc.cinova.sources.model.CinovaSourceStatus
import com.shintopc.cinova.sources.repository.InstalledPluginRecord
import com.shintopc.cinova.sources.repository.RepositoryRecord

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
    var section by remember { mutableStateOf(RepoSection.INSTALLED) }
    var repos by remember { mutableStateOf<List<RepositoryRecord>>(emptyList()) }
    var plugins by remember { mutableStateOf<List<InstalledPluginRecord>>(emptyList()) }
    var repoUrl by remember { mutableStateOf("") }
    var repoName by remember { mutableStateOf("") }
    var selectedEco by remember { mutableStateOf(CinovaEcosystem.NUVIO) }
    var message by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun reload() {
        val mgr = manager ?: return
        repos = mgr.listRepositories()
        plugins = mgr.listPlugins()
    }

    LaunchedEffect(manager) { reload() }

    if (manager == null) {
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
                    FilterChip(
                        selected = section == s,
                        onClick = { section = s },
                        label = { Text(s.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = CinovaColors.OrangePrimary.copy(alpha = 0.22f),
                            selectedLabelColor = CinovaColors.OrangeSecondary,
                            labelColor = CinovaColors.TextSecondary,
                        ),
                    )
                }
            }
            OutlinedButton(
                onClick = {
                    val report = state.syncInstalledPlugins()
                    reload()
                    message = if (report != null) {
                        "Synced: ${report.loadedIds.size} loaded, ${report.skippedIds.size} skipped, ${report.failed.size} failed."
                    } else "Sync unavailable."
                },
            ) {
                Icon(Icons.Default.Refresh, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Sync Plugins")
            }
        }

        error?.let { Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall) }
        message?.let { Text(it, color = CinovaColors.OrangeSecondary, style = MaterialTheme.typography.bodySmall) }

        val failedMap = state.lastPluginReport?.failed.orEmpty()

        when (section) {
            RepoSection.REPOSITORIES -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = repoUrl, onValueChange = { repoUrl = it; error = null },
                        label = { Text("HTTPS repository URL") }, singleLine = true,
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
                        label = { Text("Name") }, singleLine = true,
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
                                .onSuccess {
                                    repoUrl = ""; repoName = ""; error = null
                                    message = "Added repository ${it.name}."
                                    reload()
                                }
                                .onFailure { error = it.message ?: "Invalid repository URL" }
                        },
                        primary = true,
                        enabled = repoUrl.isNotBlank(),
                    ) {
                        Icon(Icons.Default.Add, null, tint = Color(0xFF0C0D10), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add", color = Color(0xFF0C0D10), fontWeight = FontWeight.Bold)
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
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                    items(repos, key = { it.url }) { r ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(CinovaColors.Surface).border(1.dp, CinovaColors.GlassBorder, RoundedCornerShape(10.dp))
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(r.name, color = CinovaColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                                Text("${r.ecosystem.label} · ${r.url}", color = CinovaColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = { manager.removeRepository(r.url); reload() }) {
                                Icon(Icons.Default.Delete, contentDescription = "Remove", tint = CinovaColors.TextSecondary)
                            }
                        }
                    }
                }
            }

            RepoSection.AVAILABLE -> {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Text(
                        text = if (repos.isEmpty()) "No repositories configured yet. Add an HTTPS repository under Repositories."
                        else "${repos.size} repository source(s) configured. Select Sync Plugins after downloading compatible manifests into scripts/.",
                        color = CinovaColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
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
