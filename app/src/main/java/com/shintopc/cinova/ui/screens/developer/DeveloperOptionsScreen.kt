/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.developer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.BuildConfig
import com.shintopc.cinova.developer.DeveloperMode
import com.shintopc.cinova.developer.DeveloperSetupManager
import com.shintopc.cinova.developer.DeveloperSetupManager.ItemStatus
import com.shintopc.cinova.online.ExtensionManager
import com.shintopc.cinova.online.OnlineRuntime
import com.shintopc.cinova.profiles.Profiles
import com.shintopc.cinova.ui.components.AppMessages
import com.shintopc.cinova.ui.components.SubPageHeader
import com.shintopc.cinova.ui.theme.BrandCoral
import com.shintopc.cinova.ui.theme.BrandGold
import com.shintopc.cinova.ui.theme.GlassFill
import com.shintopc.cinova.ui.theme.OnAccent
import com.shintopc.cinova.ui.theme.SpotifyGreen
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary
import kotlinx.coroutines.launch

/**
 * Developer Options dashboard: Extension Management (One-Time Setup, Update All, Individual Update,
 * Repair Setup), Built-in Repository Management, and Developer Diagnostics.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeveloperOptionsScreen(
    onBack: () -> Unit,
    onExitDeveloperMode: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val devEnabled by DeveloperMode.enabled.collectAsState()
    val setup by DeveloperSetupManager.setupProgress.collectAsState()
    val repos by DeveloperSetupManager.repoStatuses.collectAsState()
    val updateReport by DeveloperSetupManager.updateReport.collectAsState()
    val repairReport by DeveloperSetupManager.repairReport.collectAsState()
    val builtInExts by DeveloperSetupManager.builtInExtensions.collectAsState()
    val extSnapshot by ExtensionManager.state.collectAsState()
    val currentProfileId by Profiles.currentFlow.collectAsState()

    var showSetupItems by remember { mutableStateOf(false) }
    var showInstalledList by remember { mutableStateOf(false) }
    var showBuiltInExts by remember { mutableStateOf(false) }
    var showRepoList by remember { mutableStateOf(false) }
    var showFailedReport by remember { mutableStateOf(false) }
    var updatingSingleKey by remember { mutableStateOf<String?>(null) }

    // Lock screen immediately if Developer Mode is exited or inactive.
    LaunchedEffect(devEnabled) {
        DeveloperMode.init(context)
        if (!DeveloperMode.currentEnabled()) {
            onExitDeveloperMode()
        }
    }

    LaunchedEffect(devEnabled, currentProfileId) {
        if (devEnabled) {
            ExtensionManager.ensureLoaded(context)
            DeveloperSetupManager.loadForCurrentProfile(context)
            DeveloperSetupManager.loadBuiltInCatalog(context, force = false)
        }
    }

    if (!devEnabled) return

    val availableUpdates = remember(extSnapshot.installed, builtInExts) {
        ExtensionManager.updatesFrom(builtInExts).associate { it.first.key to it.second }
    }
    val failedReposCount = remember(repos) { repos.count { it.available == false || it.error != null } }
    val failedSetupItems = remember(setup.items) { setup.items.filter { it.status == ItemStatus.FAILED } }
    val incompatibleItems = remember(setup.items) { setup.items.filter { it.status == ItemStatus.INCOMPATIBLE } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("developer_options_screen"),
    ) {
        SubPageHeader(
            title = "Developer Options",
            subtitle = "Active · Profile $currentProfileId",
            onBack = onBack,
        ) {
            TextButton(
                onClick = {
                    DeveloperMode.exit(context)
                    onExitDeveloperMode()
                },
                modifier = Modifier.testTag("dev_exit_button"),
            ) {
                Icon(Icons.Default.Logout, contentDescription = null, tint = BrandCoral, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Exit", color = BrandCoral, fontWeight = FontWeight.SemiBold)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Section A: Extension Management
            item("sec_a") { SectionTitle("A · Extension Management") }

            item("one_time_setup") {
                DevCard(
                    title = "One-Time Setup",
                    subtitle = "Install missing extensions from built-in repositories",
                    icon = Icons.Default.Download,
                    tint = SpotifyGreen,
                    tag = "dev_one_time_setup_card",
                ) {
                    if (setup.interrupted) {
                        Text(
                            "Previous setup was interrupted. Saved progress was restored.",
                            color = BrandGold,
                            fontSize = 12.sp,
                        )
                    }
                    if (setup.total > 0 || setup.inProgress) {
                        Text(
                            "Setup Progress: ${setup.completedCount} / ${setup.total}",
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            modifier = Modifier.testTag("dev_setup_progress_text"),
                        )
                        LinearProgressIndicator(
                            progress = { setup.fraction },
                            color = SpotifyGreen,
                            trackColor = GlassFill,
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        )
                        if (setup.currentExtension != null) {
                            Text(
                                "Installing: ${setup.currentExtension}",
                                color = BrandGold,
                                fontSize = 12.sp,
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            StatPill("Installed", setup.installedCount, SpotifyGreen)
                            StatPill("Already Installed", setup.alreadyInstalledCount, TextSecondary)
                            StatPill("Failed", setup.failedCount, if (setup.failedCount > 0) BrandCoral else TextSecondary)
                            StatPill("Remaining", setup.remainingCount, BrandGold)
                        }
                    }
                    setup.summaryError?.let { err ->
                        Text(err, color = BrandCoral, fontSize = 12.sp)
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { scope.launch { DeveloperSetupManager.runOneTimeSetup(context, retryFailedOnly = false) } },
                            enabled = !setup.inProgress,
                            colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                            modifier = Modifier.testTag("dev_install_all_btn"),
                        ) {
                            Text(if (setup.inProgress) "Installing…" else "Install All", fontWeight = FontWeight.Bold)
                        }
                        if (setup.hasFailed && !setup.inProgress) {
                            OutlinedButton(
                                onClick = { scope.launch { DeveloperSetupManager.runOneTimeSetup(context, retryFailedOnly = true) } },
                                modifier = Modifier.testTag("dev_retry_failed_setup_btn"),
                            ) {
                                Text("Retry Failed (${setup.failedCount})")
                            }
                        }
                        if (setup.items.isNotEmpty()) {
                            TextButton(onClick = { showSetupItems = !showSetupItems }) {
                                Text(if (showSetupItems) "Hide Details" else "View Details (${setup.items.size})", color = BrandGold)
                            }
                        }
                    }
                    if (showSetupItems && setup.items.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            setup.items.take(80).forEach { item ->
                                StatusLine(
                                    name = item.name,
                                    detail = item.error ?: "${item.repoName} · v${item.version}",
                                    status = item.status.name,
                                    color = when (item.status) {
                                        ItemStatus.INSTALLED, ItemStatus.ALREADY_INSTALLED -> SpotifyGreen
                                        ItemStatus.FAILED -> BrandCoral
                                        ItemStatus.INSTALLING -> BrandGold
                                        else -> TextSecondary
                                    },
                                )
                            }
                        }
                    }
                }
            }

            item("update_all") {
                DevCard(
                    title = "Update All Extensions",
                    subtitle = "${availableUpdates.size} update${if (availableUpdates.size == 1) "" else "s"} available across ${extSnapshot.installed.size} installed",
                    icon = Icons.Default.SystemUpdate,
                    tint = BrandGold,
                    tag = "dev_update_all_card",
                ) {
                    if (updateReport.inProgress) {
                        LinearProgressIndicator(color = BrandGold, modifier = Modifier.fillMaxWidth())
                        updateReport.currentExtension?.let { Text("Updating: $it", color = BrandGold, fontSize = 12.sp) }
                    } else if (updateReport.timestamp > 0L) {
                        Text(
                            "Last run: ${updateReport.updatedCount} updated · ${updateReport.failedCount} failed (checked ${updateReport.checkedCount})",
                            color = TextSecondary,
                            fontSize = 12.sp,
                        )
                        updateReport.error?.let { Text(it, color = BrandCoral, fontSize = 12.sp) }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { scope.launch { DeveloperSetupManager.runUpdateAll(context) } },
                            enabled = !updateReport.inProgress && !setup.inProgress,
                            colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent),
                            modifier = Modifier.testTag("dev_update_all_btn"),
                        ) {
                            Text(if (updateReport.inProgress) "Updating…" else "Update All", fontWeight = FontWeight.Bold)
                        }
                        if (updateReport.failedCount > 0 && !updateReport.inProgress) {
                            val failedKeys = updateReport.results.filter { !it.success }.map { it.key }.toSet()
                            OutlinedButton(onClick = { scope.launch { DeveloperSetupManager.runUpdateAll(context, failedKeys) } }) {
                                Text("Retry Failed (${updateReport.failedCount})")
                            }
                        }
                    }
                }
            }

            item("repair_setup") {
                DevCard(
                    title = "Repair Setup",
                    subtitle = "Inspect installed extensions, check repos, and retry recoverable failures",
                    icon = Icons.Default.Build,
                    tint = BrandGold,
                    tag = "dev_repair_setup_card",
                ) {
                    if (repairReport.inProgress) {
                        LinearProgressIndicator(color = BrandGold, modifier = Modifier.fillMaxWidth())
                    } else if (repairReport.timestamp > 0L) {
                        Text(
                            "Healthy: ${repairReport.healthyCount} · Issues: ${repairReport.issuesFound} · Repaired: ${repairReport.repairedCount} · Unrecovered: ${repairReport.unrecoveredCount}",
                            color = TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            "Repositories reachable: ${repairReport.repoChecksOk} ok · ${repairReport.repoChecksFailed} failed",
                            color = TextSecondary,
                            fontSize = 12.sp,
                        )
                        repairReport.entries.forEach { entry ->
                            StatusLine(
                                name = entry.name,
                                detail = "${entry.issue} → ${entry.detail}",
                                status = if (entry.repaired) "REPAIRED" else "UNRECOVERED",
                                color = if (entry.repaired) SpotifyGreen else BrandCoral,
                            )
                        }
                    }
                    Button(
                        onClick = { scope.launch { DeveloperSetupManager.runRepairSetup(context) } },
                        enabled = !repairReport.inProgress && !setup.inProgress,
                        colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent),
                        modifier = Modifier.testTag("dev_repair_btn"),
                    ) {
                        Text(if (repairReport.inProgress) "Repairing…" else "Run Repair Setup", fontWeight = FontWeight.Bold)
                    }
                }
            }

            item("inspect_extensions") {
                DevCard(
                    title = "Installed & Built-in Extensions",
                    subtitle = "Installed: ${extSnapshot.installed.size} · Built-in catalog: ${builtInExts.size}",
                    icon = Icons.Default.Extension,
                    tint = TextPrimary,
                    tag = "dev_inspect_extensions_card",
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showInstalledList = !showInstalledList }) {
                            Text(if (showInstalledList) "Hide Installed" else "View Installed (${extSnapshot.installed.size})")
                        }
                        OutlinedButton(onClick = { showBuiltInExts = !showBuiltInExts }) {
                            Text(if (showBuiltInExts) "Hide Built-in" else "View Built-in (${builtInExts.size})")
                        }
                    }
                    if (showInstalledList) {
                        if (extSnapshot.installed.isEmpty()) {
                            Text("No extensions installed in this profile.", color = TextTertiary, fontSize = 12.sp)
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                extSnapshot.installed.forEach { ext ->
                                    val info = extSnapshot.info(ext.key)
                                    val update = availableUpdates[ext.key]
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(GlassFill)
                                            .padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(ext.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "v${ext.version} · ${ext.repoName}" + (info.error?.let { " · Error: $it" } ?: ""),
                                                color = if (info.error != null) BrandCoral else TextSecondary,
                                                fontSize = 11.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (update != null) {
                                            TextButton(
                                                enabled = updatingSingleKey == null,
                                                onClick = {
                                                    scope.launch {
                                                        updatingSingleKey = ext.key
                                                        val res = DeveloperSetupManager.updateSingle(context, ext)
                                                        updatingSingleKey = null
                                                        if (res.success) AppMessages.success(context, "${ext.name} updated to v${res.toVersion}")
                                                        else AppMessages.error(context, res.error ?: "Update failed")
                                                    }
                                                },
                                            ) {
                                                Text(if (updatingSingleKey == ext.key) "Updating…" else "Update v${update.version}", color = BrandGold, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (showBuiltInExts) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            builtInExts.take(80).forEach { r ->
                                StatusLine(
                                    name = r.name,
                                    detail = "${r.repoName} · v${r.version} · API ${r.apiVersion}",
                                    status = if (r.apiVersion > OnlineRuntime.API_VERSION) "INCOMPATIBLE" else "AVAILABLE",
                                    color = if (r.apiVersion > OnlineRuntime.API_VERSION) BrandCoral else TextSecondary,
                                )
                            }
                        }
                    }
                }
            }

            // Section B: Repository Management
            item("sec_b") { SectionTitle("B · Repository Management") }

            item("repo_management") {
                DevCard(
                    title = "Built-in Repositories",
                    subtitle = "${repos.size} configured · $failedReposCount failed",
                    icon = Icons.Default.FolderSpecial,
                    tint = BrandGold,
                    tag = "dev_repo_management_card",
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { scope.launch { DeveloperSetupManager.syncBuiltInRepos(context, failedOnly = false) } },
                            colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent),
                            modifier = Modifier.testTag("dev_sync_repos_btn"),
                        ) {
                            Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sync & Check Availability", fontWeight = FontWeight.Bold)
                        }
                        if (failedReposCount > 0) {
                            OutlinedButton(
                                onClick = { scope.launch { DeveloperSetupManager.syncBuiltInRepos(context, failedOnly = true) } },
                                modifier = Modifier.testTag("dev_retry_failed_repos_btn"),
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Retry Failed ($failedReposCount)")
                            }
                        }
                        OutlinedButton(onClick = { showRepoList = !showRepoList }) {
                            Text(if (showRepoList) "Hide Repos" else "View Repos (${repos.size})")
                        }
                    }
                    if (showRepoList) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            repos.forEach { r ->
                                val statusText = when {
                                    r.syncing -> "SYNCING"
                                    r.available == true -> "OK (${r.extensionCount})"
                                    r.available == false -> "FAILED"
                                    else -> "UNCHECKED"
                                }
                                val statusColor = when {
                                    r.syncing -> BrandGold
                                    r.available == true -> SpotifyGreen
                                    r.available == false -> BrandCoral
                                    else -> TextSecondary
                                }
                                StatusLine(
                                    name = r.name,
                                    detail = r.error ?: "${r.ecosystem.name} · ${r.url}",
                                    status = statusText,
                                    color = statusColor,
                                )
                            }
                        }
                    }
                }
            }

            // Section C: Developer Tools
            item("sec_c") { SectionTitle("C · Developer Tools") }

            item("dev_tools") {
                DevCard(
                    title = "Reports, Compatibility & Diagnostics",
                    subtitle = "App v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · Runtime API v${OnlineRuntime.API_VERSION}",
                    icon = Icons.Default.Info,
                    tint = TextPrimary,
                    tag = "dev_tools_card",
                ) {
                    StatusLine(
                        name = "Active Profile & Isolation",
                        detail = "Profile ID: $currentProfileId · Mode: ${Profiles.currentContentMode().name}",
                        status = "ISOLATED",
                        color = SpotifyGreen,
                    )
                    StatusLine(
                        name = "Loaded Providers & Missing Files",
                        detail = "${extSnapshot.enabledCount} active extensions · ${ExtensionManager.missingFiles(context).size} missing files",
                        status = if (ExtensionManager.missingFiles(context).isEmpty()) "HEALTHY" else "NEEDS REPAIR",
                        color = if (ExtensionManager.missingFiles(context).isEmpty()) SpotifyGreen else BrandCoral,
                    )
                    StatusLine(
                        name = "Extension Compatibility",
                        detail = "Incompatible in catalog: ${incompatibleItems.size} (requires API > ${OnlineRuntime.API_VERSION})",
                        status = if (incompatibleItems.isEmpty()) "COMPATIBLE" else "${incompatibleItems.size} SKIPPED",
                        color = if (incompatibleItems.isEmpty()) SpotifyGreen else BrandGold,
                    )
                    if (failedSetupItems.isNotEmpty()) {
                        OutlinedButton(onClick = { showFailedReport = !showFailedReport }) {
                            Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = BrandCoral, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (showFailedReport) "Hide Failed Report" else "Failed Installation Report (${failedSetupItems.size})")
                        }
                        if (showFailedReport) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                failedSetupItems.forEach { item ->
                                    StatusLine(
                                        name = item.name,
                                        detail = item.error ?: "Unknown error",
                                        status = "FAILED",
                                        color = BrandCoral,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item("exit_dev_card") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(BrandCoral.copy(alpha = 0.12f))
                        .border(1.dp, BrandCoral.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        .clickable {
                            DeveloperMode.exit(context)
                            onExitDeveloperMode()
                        }
                        .padding(16.dp)
                        .testTag("dev_exit_card"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(Icons.Default.Logout, contentDescription = null, tint = BrandCoral, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Exit Developer Mode", color = BrandCoral, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        color = BrandGold,
        fontWeight = FontWeight.Bold,
        fontSize = 13.sp,
        modifier = Modifier.padding(top = 4.dp, start = 4.dp),
    )
}

@Composable
private fun DevCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    tag: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(GlassFill)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
            .padding(16.dp)
            .testTag(tag),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = TextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(subtitle, color = TextSecondary, fontSize = 12.sp)
            }
        }
        content()
    }
}

@Composable
private fun StatPill(label: String, count: Int, color: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = color, modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(4.dp))
        Text("$label: $count", color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun StatusLine(name: String, detail: String, status: String, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.22f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = TextTertiary, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text(status, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}
