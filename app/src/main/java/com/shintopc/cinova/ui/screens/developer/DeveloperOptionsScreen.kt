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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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
import com.shintopc.cinova.developer.DeveloperSetupManager.SetupFilter
import com.shintopc.cinova.online.ExtensionFormats
import com.shintopc.cinova.online.ExtensionManager
import com.shintopc.cinova.online.OnlineRuntime
import com.shintopc.cinova.profiles.Profiles
import com.shintopc.cinova.sources.directory.MySourcesStore
import com.shintopc.cinova.sources.directory.SourceDirectoryCatalog
import com.shintopc.cinova.sources.directory.SourceEcosystem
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
    val repoExtReport by DeveloperSetupManager.repoExtInstallReport.collectAsState()
    val builtInExts by DeveloperSetupManager.builtInExtensions.collectAsState()
    val extSnapshot by ExtensionManager.state.collectAsState()
    val currentProfileId by Profiles.currentFlow.collectAsState()
    val dirState by SourceDirectoryCatalog.state.collectAsState()
    val mySources by MySourcesStore.sources.collectAsState()

    var showSetupItems by remember { mutableStateOf(false) }
    var showCustomizeSetup by remember { mutableStateOf(false) }
    var selectedCategories by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedLanguages by remember { mutableStateOf<Set<String>>(emptySet()) }
    var includeNsfwSetup by remember { mutableStateOf(false) }
    var showInstalledList by remember { mutableStateOf(false) }
    var showBuiltInExts by remember { mutableStateOf(false) }
    var showRepoList by remember { mutableStateOf(false) }
    var showPrebuiltCatalog by remember { mutableStateOf(true) }
    var selectedCategory by remember { mutableStateOf<SourceEcosystem?>(null) }
    var showCustomizeRepoExts by remember { mutableStateOf(false) }
    var repoExtCategories by remember { mutableStateOf<Set<String>>(emptySet()) }
    var repoExtLanguages by remember { mutableStateOf<Set<String>>(emptySet()) }
    var repoExtIncludeNsfw by remember { mutableStateOf(false) }
    var installingRepoUrl by remember { mutableStateOf<String?>(null) }
    var installingAllRepos by remember { mutableStateOf(false) }
    var showFailedReport by remember { mutableStateOf(false) }
    var updatingSingleKey by remember { mutableStateOf<String?>(null) }
    var showClassicTools by remember { mutableStateOf(false) }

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
            MySourcesStore.start(context.applicationContext)
            SourceDirectoryCatalog.load(context.applicationContext)
            DeveloperSetupManager.loadForCurrentProfile(context)
            DeveloperSetupManager.loadBuiltInCatalog(context, force = false)
        }
    }

    if (!devEnabled) return

    val prebuiltRepos = remember(dirState) {
        (dirState as? SourceDirectoryCatalog.State.Ready)?.repos ?: SourceDirectoryCatalog.seedRepos()
    }
    val groupedPrebuilt = remember(prebuiltRepos) {
        prebuiltRepos
            .filter { it.ecosystem != SourceEcosystem.UNSUPPORTED }
            .groupBy { it.ecosystem }
            .entries
            .sortedBy { it.key.ordinal }
    }
    val addedRepoUrls = remember(mySources, extSnapshot.repos) {
        (mySources.map { it.url } + extSnapshot.repos.map { it.url })
            .map { it.trimEnd('/').lowercase() }
            .toSet()
    }

    val availableUpdates = remember(extSnapshot.installed, builtInExts) {
        ExtensionManager.updatesFrom(builtInExts).associate { it.first.key to it.second }
    }
    val failedReposCount = remember(repos) { repos.count { it.available == false || it.error != null } }
    val failedSetupItems = remember(setup.items) { setup.items.filter { it.status == ItemStatus.FAILED } }
    val incompatibleItems = remember(setup.items) { setup.items.filter { it.status == ItemStatus.INCOMPATIBLE } }
    val availableCategories = remember(builtInExts) {
        val discovered = builtInExts
            .flatMap { it.categories.ifEmpty { ExtensionFormats.categoriesOf(it.tvTypes) } }
            .distinct()
        if (discovered.isNotEmpty()) discovered
        else listOf("Movies", "TV", "Anime", "Asian drama", "Live", "Documentary", "Cartoon")
    }
    val availableLanguages = remember(builtInExts) {
        val pinned = listOf("en", "ml", "hi", "ta", "ja", "ko")
        val discovered = builtInExts
            .mapNotNull { DeveloperSetupManager.normalizeLanguage(it.language).takeIf(String::isNotBlank) }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(12)
            .map { it.key }
        (pinned + discovered).distinct()
    }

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

        // Keep NSFW only profile mode, Hybrid Unified Search, and CINOVA NEXUS toggles accessible at the top of Developer Options.
        NsfwOnlyProfileModeToggle(context)
        UnifiedSearchModeToggle(context)
        NexusSearchModeToggle(context)

        if (!showClassicTools) {
            com.shintopc.cinova.ui.screens.developer.installer.SmartInstallerWorkspace(
                onOpenLegacyTools = { showClassicTools = true },
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                OutlinedButton(
                    onClick = { showClassicTools = false },
                    modifier = Modifier.testTag("dev_open_smart_installer_btn"),
                ) {
                    Text("Open Smart Installer", color = BrandGold, fontWeight = FontWeight.Bold)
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
                val setupFilter = remember(selectedCategories, selectedLanguages, includeNsfwSetup) {
                    SetupFilter(
                        categories = selectedCategories,
                        languages = selectedLanguages,
                        includeNsfw = includeNsfwSetup,
                    )
                }
                val matchingCount = remember(builtInExts, setupFilter) {
                    if (builtInExts.isEmpty()) 0
                    else builtInExts.count { DeveloperSetupManager.matchesFilter(it, setupFilter) }
                }
                DevCard(
                    title = "One-Time Setup",
                    subtitle = "Customize and install missing extensions by category or language",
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
                            onClick = { scope.launch { DeveloperSetupManager.runOneTimeSetup(context, retryFailedOnly = false, filter = setupFilter) } },
                            enabled = !setup.inProgress,
                            colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                            modifier = Modifier.testTag("dev_install_all_btn"),
                        ) {
                            val label = when {
                                setup.inProgress -> "Installing…"
                                selectedCategories.isNotEmpty() || selectedLanguages.isNotEmpty() ->
                                    if (builtInExts.isNotEmpty()) "Install Selected ($matchingCount)" else "Install Selected"
                                else -> "Install All"
                            }
                            Text(label, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { showCustomizeSetup = !showCustomizeSetup },
                            modifier = Modifier.testTag("dev_customize_setup_btn"),
                        ) {
                            Text(if (showCustomizeSetup) "Hide Filters" else "Customize")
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
                    if (showCustomizeSetup) {
                        ExtensionFilterChips(
                            availableCategories = availableCategories,
                            selectedCategories = selectedCategories,
                            onCategoriesChange = { selectedCategories = it },
                            availableLanguages = availableLanguages,
                            selectedLanguages = selectedLanguages,
                            onLanguagesChange = { selectedLanguages = it },
                            includeNsfw = includeNsfwSetup,
                            onIncludeNsfwChange = { includeNsfwSetup = it },
                            matchingSummary = if (builtInExts.isNotEmpty()) "$matchingCount matching extensions" else null,
                        )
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

            item("prebuilt_repos_categorized") {
                val visibleGroups = remember(groupedPrebuilt, selectedCategory) {
                    if (selectedCategory == null) groupedPrebuilt else groupedPrebuilt.filter { it.key == selectedCategory }
                }
                val visibleRepos = remember(visibleGroups) { visibleGroups.flatMap { it.value } }
                val unaddedVisible = remember(visibleRepos, addedRepoUrls) {
                    visibleRepos.filter { it.url.trimEnd('/').lowercase() !in addedRepoUrls }
                }
                DevCard(
                    title = "Prebuilt Repositories",
                    subtitle = "${prebuiltRepos.size} repositories across ${groupedPrebuilt.size} categories",
                    icon = Icons.Default.FolderSpecial,
                    tint = SpotifyGreen,
                    tag = "dev_prebuilt_repos_card",
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            enabled = unaddedVisible.isNotEmpty() && !installingAllRepos && installingRepoUrl == null && !repoExtReport.inProgress,
                            onClick = {
                                scope.launch {
                                    installingAllRepos = true
                                    var added = 0
                                    for (repo in unaddedVisible) {
                                        installingRepoUrl = repo.url
                                        MySourcesStore.addSource(context, repo.url, repo).onSuccess { added++ }
                                    }
                                    installingRepoUrl = null
                                    installingAllRepos = false
                                    AppMessages.success(context, "Added $added of ${unaddedVisible.size} repositories")
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                            modifier = Modifier.testTag("dev_install_all_prebuilt_repos_btn"),
                        ) {
                            Text(
                                if (installingAllRepos) "Adding…" else "Add All (${unaddedVisible.size})",
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        val repoExtFilter = remember(repoExtCategories, repoExtLanguages, repoExtIncludeNsfw) {
                            SetupFilter(
                                categories = repoExtCategories,
                                languages = repoExtLanguages,
                                includeNsfw = repoExtIncludeNsfw,
                            )
                        }
                        val hasCustomExtFilter = repoExtCategories.isNotEmpty() || repoExtLanguages.isNotEmpty() || repoExtIncludeNsfw
                        Button(
                            enabled = addedRepoUrls.isNotEmpty() && !installingAllRepos && installingRepoUrl == null && !repoExtReport.inProgress,
                            onClick = {
                                scope.launch {
                                    val report = DeveloperSetupManager.installAllFromInstalledRepos(
                                        context = context,
                                        ecosystemFilter = selectedCategory,
                                        filter = repoExtFilter,
                                    )
                                    when {
                                        report.error != null -> AppMessages.error(context, report.error)
                                        report.total == 0 -> AppMessages.success(context, "All matching extensions from installed repos are already installed (${report.skippedCount} skipped)")
                                        report.failedCount > 0 && report.installedCount == 0 -> AppMessages.error(context, "Failed to install ${report.failedCount} extensions")
                                        else -> AppMessages.success(
                                            context,
                                            "Installed ${report.installedCount} extensions (${report.skippedCount} skipped, ${report.failedCount} failed)",
                                        )
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent),
                            modifier = Modifier.testTag("dev_install_all_repo_extensions_btn"),
                        ) {
                            val extBtnLabel = when {
                                repoExtReport.inProgress && repoExtReport.total > 0 -> "Installing ${repoExtReport.completed}/${repoExtReport.total}…"
                                repoExtReport.inProgress -> "Scanning…"
                                selectedCategory != null -> "Install ${selectedCategory!!.label} Extensions"
                                hasCustomExtFilter -> "Install Selected Extensions"
                                else -> "Install All Extensions"
                            }
                            Text(extBtnLabel, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { showCustomizeRepoExts = !showCustomizeRepoExts },
                            modifier = Modifier.testTag("dev_customize_repo_ext_btn"),
                        ) {
                            Text(if (showCustomizeRepoExts) "Hide Filters" else "Customize Extensions")
                        }
                        OutlinedButton(onClick = { showPrebuiltCatalog = !showPrebuiltCatalog }) {
                            Text(if (showPrebuiltCatalog) "Hide Categories" else "Browse Categories")
                        }
                    }
                    if (showCustomizeRepoExts) {
                        ExtensionFilterChips(
                            availableCategories = availableCategories,
                            selectedCategories = repoExtCategories,
                            onCategoriesChange = { repoExtCategories = it },
                            availableLanguages = availableLanguages,
                            selectedLanguages = repoExtLanguages,
                            onLanguagesChange = { repoExtLanguages = it },
                            includeNsfw = repoExtIncludeNsfw,
                            onIncludeNsfwChange = { repoExtIncludeNsfw = it },
                            matchingSummary = selectedCategory?.let { "Ecosystem: ${it.label}" },
                        )
                    }
                    if (repoExtReport.inProgress || repoExtReport.timestamp > 0L || repoExtReport.error != null) {
                        if (repoExtReport.inProgress && repoExtReport.total > 0) {
                            LinearProgressIndicator(
                                progress = { repoExtReport.fraction },
                                color = BrandGold,
                                trackColor = GlassFill,
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            )
                        }
                        repoExtReport.currentExtension?.let { extName ->
                            Text(
                                "Installing: $extName",
                                color = BrandGold,
                                fontSize = 12.sp,
                            )
                        }
                        repoExtReport.error?.let { err ->
                            Text(err, color = BrandCoral, fontSize = 12.sp)
                        }
                        if (!repoExtReport.inProgress && repoExtReport.timestamp > 0L) {
                            Text(
                                "Extensions: ${repoExtReport.installedCount} installed · ${repoExtReport.skippedCount} already installed · ${repoExtReport.failedCount} failed",
                                color = TextSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier.testTag("dev_install_all_repo_extensions_summary"),
                            )
                        }
                    }
                    if (showPrebuiltCatalog) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FilterChip(
                                selected = selectedCategory == null,
                                onClick = { selectedCategory = null },
                                label = { Text("All (${prebuiltRepos.size})") },
                                modifier = Modifier.testTag("dev_repo_cat_all"),
                            )
                            groupedPrebuilt.forEach { (eco, list) ->
                                FilterChip(
                                    selected = selectedCategory == eco,
                                    onClick = { selectedCategory = if (selectedCategory == eco) null else eco },
                                    label = { Text("${eco.label} (${list.size})") },
                                    modifier = Modifier.testTag("dev_repo_cat_${eco.name.lowercase()}"),
                                )
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            visibleGroups.forEach { (eco, list) ->
                                Text(
                                    text = "${eco.label} (${list.size})",
                                    color = BrandGold,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                list.forEach { repo ->
                                    val isAdded = repo.url.trimEnd('/').lowercase() in addedRepoUrls
                                    val isBusy = installingRepoUrl == repo.url
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color.Black.copy(alpha = 0.22f))
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                repo.name,
                                                color = TextPrimary,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                "${repo.developer} · ${repo.description}",
                                                color = TextTertiary,
                                                fontSize = 11.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        TextButton(
                                            enabled = !isAdded && !isBusy && !installingAllRepos,
                                            onClick = {
                                                scope.launch {
                                                    installingRepoUrl = repo.url
                                                    MySourcesStore.addSource(context, repo.url, repo)
                                                        .onSuccess { AppMessages.success(context, "Added ${repo.name}") }
                                                        .onFailure { AppMessages.error(context, it.message ?: "Failed to add ${repo.name}") }
                                                    installingRepoUrl = null
                                                }
                                            },
                                        ) {
                                            Text(
                                                text = when {
                                                    isAdded -> "Added"
                                                    isBusy -> "Adding…"
                                                    else -> "Install"
                                                },
                                                color = if (isAdded) TextTertiary else SpotifyGreen,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                }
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
                    val ecoProblems by com.shintopc.cinova.sources.ecosystem.EcosystemRegistry.problems.collectAsState()
                    val diagEntries by com.shintopc.cinova.online.SearchDiagnostics.entries.collectAsState()
                    StatusLine(
                        name = "Script Ecosystem Problems",
                        detail = if (ecoProblems.isEmpty()) "No script runtime/integrity issues" else ecoProblems.entries.take(3).joinToString("; ") { "${it.key}: ${it.value}" },
                        status = if (ecoProblems.isEmpty()) "OK" else "${ecoProblems.size} ISSUE(S)",
                        color = if (ecoProblems.isEmpty()) SpotifyGreen else BrandCoral,
                    )
                    if (diagEntries.isNotEmpty()) {
                        val okCount = diagEntries.count { it.error == null && !it.cancelled }
                        val failCount = diagEntries.count { it.error != null }
                        val avgMs = diagEntries.map { it.durationMs }.average().toLong()
                        StatusLine(
                            name = "Recent Search Telemetry",
                            detail = "${diagEntries.size} providers probed · $okCount ok, $failCount failed · avg ${avgMs}ms",
                            status = if (failCount == 0) "HEALTHY" else "$failCount FAIL",
                            color = if (failCount == 0) SpotifyGreen else BrandGold,
                        )
                    }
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
}

@Composable
private fun NsfwOnlyProfileModeToggle(context: android.content.Context) {
    val allowNsfwOnly by DeveloperMode.allowNsfwOnlyProfileMode.collectAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "Show \"NSFW only\" in Profile settings",
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Allow selecting the NSFW only content filter when editing profiles",
                color = TextTertiary,
                fontSize = 11.sp,
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = allowNsfwOnly,
            onCheckedChange = { DeveloperMode.setNsfwOnlyProfileModeAllowed(context, it) },
            modifier = Modifier.testTag("dev_allow_nsfw_only_toggle"),
        )
    }
}

@Composable
private fun UnifiedSearchModeToggle(context: android.content.Context) {
    var unifiedSearchOn by remember {
        mutableStateOf(
            com.shintopc.cinova.FeatureFlags.on(
                context,
                com.shintopc.cinova.FeatureFlags.Flag.UNIFIED_SEARCH,
            ),
        )
    }
    val nexusOverrides = com.shintopc.cinova.FeatureFlags.isOn(com.shintopc.cinova.FeatureFlags.Flag.NEXUS_SEARCH)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("dev_unified_search_card"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "Experimental: Hybrid Unified Search",
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = when {
                    nexusOverrides -> "Overridden while CINOVA NEXUS is ON"
                    unifiedSearchOn -> "ON — grouped cards with source picker"
                    else -> "OFF — classic per-provider search grid"
                },
                color = TextTertiary,
                fontSize = 11.sp,
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = unifiedSearchOn,
            onCheckedChange = { enabled ->
                unifiedSearchOn = enabled
                com.shintopc.cinova.FeatureFlags.set(
                    context,
                    com.shintopc.cinova.FeatureFlags.Flag.UNIFIED_SEARCH,
                    enabled,
                )
                if (!enabled) com.shintopc.cinova.online.UnifiedSearchMemory.clear()
                AppMessages.info(
                    context,
                    if (enabled) "Unified Search enabled" else "Unified Search disabled",
                )
            },
            modifier = Modifier.testTag("dev_unified_search_switch"),
        )
    }
}

@Composable
private fun NexusSearchModeToggle(context: android.content.Context) {
    var nexusOn by remember {
        mutableStateOf(
            com.shintopc.cinova.FeatureFlags.on(
                context,
                com.shintopc.cinova.FeatureFlags.Flag.NEXUS_SEARCH,
            ),
        )
    }
    var showStats by remember { mutableStateOf(false) }
    val stats by com.shintopc.cinova.online.nexus.SearchAnalytics.snapshot.collectAsState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("dev_nexus_search_card"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "CINOVA NEXUS (Multi-Source Engine)",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (nexusOn) "ON — scheduled, local-first, incremental search" else "OFF — uses Unified/Classic search flag",
                    color = TextTertiary,
                    fontSize = 11.sp,
                )
            }
            Spacer(Modifier.width(10.dp))
            Switch(
                checked = nexusOn,
                onCheckedChange = { enabled ->
                    nexusOn = enabled
                    com.shintopc.cinova.FeatureFlags.set(
                        context,
                        com.shintopc.cinova.FeatureFlags.Flag.NEXUS_SEARCH,
                        enabled,
                    )
                    if (!enabled) {
                        com.shintopc.cinova.online.nexus.NexusSearchEngine.cancel()
                    }
                    AppMessages.info(
                        context,
                        if (enabled) "CINOVA NEXUS enabled" else "CINOVA NEXUS disabled",
                    )
                },
                modifier = Modifier.testTag("dev_nexus_search_switch"),
            )
        }
        if (nexusOn || stats.queriesMeasured > 0L) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (showStats) "Hide NEXUS Diagnostics" else "View NEXUS Diagnostics (${stats.queriesMeasured} queries)",
                color = BrandGold,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable { showStats = !showStats }
                    .padding(vertical = 2.dp)
                    .testTag("dev_nexus_stats_toggle"),
            )
            if (showStats) {
                Spacer(Modifier.height(4.dp))
                val fmt: (Long?) -> String = { it?.let { v -> "${v}ms" } ?: "—" }
                val hitPct = String.format(java.util.Locale.US, "%.0f%%", stats.cacheHitRatio * 100.0)
                Text(
                    text = buildString {
                        append("First local: ${fmt(stats.queryToFirstLocalMs)} · First provider: ${fmt(stats.queryToFirstProviderMs)}\n")
                        append("First live: ${fmt(stats.queryToFirstLiveMs)} · First grouped: ${fmt(stats.queryToFirstGroupedMs)}\n")
                        append("Total: ${fmt(stats.totalCompletionMs)} (${stats.completedProviders}/${stats.totalProviders}) · Group: ${stats.lastGroupingMs}ms · Rank: ${stats.lastRankingMs}ms\n")
                        append("Cache hit: $hitPct (fresh ${stats.cacheHits}, stale ${stats.staleHits}, miss ${stats.cacheMisses})\n")
                        append("Parsed: ${stats.parsedItemsCount} · Reused: ${stats.reusedParsedCount} · Skipped ops: ${stats.skippedProviderOps}\n")
                        append("Details: ${fmt(stats.detailsLoadMs)} (hit=${stats.detailsCacheHit ?: "—"}) · Fallback: ${fmt(stats.lastFallbackDurationMs)}")
                    },
                    color = TextSecondary,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.testTag("dev_nexus_stats_body"),
                )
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExtensionFilterChips(
    availableCategories: List<String>,
    selectedCategories: Set<String>,
    onCategoriesChange: (Set<String>) -> Unit,
    availableLanguages: List<String>,
    selectedLanguages: Set<String>,
    onLanguagesChange: (Set<String>) -> Unit,
    includeNsfw: Boolean,
    onIncludeNsfwChange: (Boolean) -> Unit,
    matchingSummary: String? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Categories", color = BrandGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilterChip(
                selected = selectedCategories.isEmpty(),
                onClick = { onCategoriesChange(emptySet()) },
                label = { Text("All") },
            )
            availableCategories.forEach { cat ->
                val display = if (cat == "TV") "Series (TV)" else cat
                val selected = cat in selectedCategories
                FilterChip(
                    selected = selected,
                    onClick = {
                        onCategoriesChange(if (selected) selectedCategories - cat else selectedCategories + cat)
                    },
                    label = { Text(display) },
                )
            }
        }
        if (availableLanguages.isNotEmpty()) {
            Text("Languages", color = BrandGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = selectedLanguages.isEmpty(),
                    onClick = { onLanguagesChange(emptySet()) },
                    label = { Text("All") },
                )
                availableLanguages.forEach { lang ->
                    val selected = lang in selectedLanguages
                    val label = if (lang == "ml") "Malayalam (ML)" else lang.uppercase()
                    FilterChip(
                        selected = selected,
                        onClick = {
                            onLanguagesChange(if (selected) selectedLanguages - lang else selectedLanguages + lang)
                        },
                        label = { Text(label) },
                    )
                }
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilterChip(
                selected = includeNsfw,
                onClick = { onIncludeNsfwChange(!includeNsfw) },
                label = { Text("Include 18+") },
            )
            if (matchingSummary != null) {
                Text(
                    matchingSummary,
                    color = TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
        }
    }
}
