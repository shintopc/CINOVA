/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.ui.screens.developer.installer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shintopc.cinova.developer.DeveloperSetupManager
import com.shintopc.cinova.developer.installer.AutoSelectionEngine
import com.shintopc.cinova.developer.installer.DiscoveryProgressState
import com.shintopc.cinova.developer.installer.InstallItemStatus
import com.shintopc.cinova.developer.installer.InstallerCatalogs
import com.shintopc.cinova.developer.installer.InstallerMode
import com.shintopc.cinova.developer.installer.ManagedInstalledExtension
import com.shintopc.cinova.developer.installer.NsfwStrictPolicyEngine
import com.shintopc.cinova.developer.installer.OneTapInstallerEngine
import com.shintopc.cinova.developer.installer.OneTapRunPhase
import com.shintopc.cinova.developer.installer.RepoEligibilityCategory
import com.shintopc.cinova.developer.installer.RepoEvaluation
import com.shintopc.cinova.developer.installer.RepoSelectionSummary
import com.shintopc.cinova.developer.installer.SafetyClassification
import com.shintopc.cinova.developer.installer.SafetyClassifier
import com.shintopc.cinova.developer.installer.SmartExtensionItem
import com.shintopc.cinova.developer.installer.SmartInstallerEngine
import com.shintopc.cinova.developer.installer.SmartInstallerProfilesStore
import com.shintopc.cinova.developer.installer.SmartRepoItem
import com.shintopc.cinova.developer.installer.WizardStage
import com.shintopc.cinova.online.ExtensionManager
import com.shintopc.cinova.profiles.Profiles
import com.shintopc.cinova.sources.directory.Compatibility
import com.shintopc.cinova.sources.directory.MySourcesStore
import com.shintopc.cinova.sources.directory.SourceEcosystem
import com.shintopc.cinova.sources.directory.TrustClassification
import com.shintopc.cinova.ui.components.AppMessages
import com.shintopc.cinova.ui.theme.BrandCoral
import com.shintopc.cinova.ui.theme.BrandGold
import com.shintopc.cinova.ui.theme.GlassFill
import com.shintopc.cinova.ui.theme.OnAccent
import com.shintopc.cinova.ui.theme.SpotifyGreen
import com.shintopc.cinova.ui.theme.TextPrimary
import com.shintopc.cinova.ui.theme.TextSecondary
import com.shintopc.cinova.ui.theme.TextTertiary
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartInstallerWorkspace(
    onOpenLegacyTools: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentProfileId by Profiles.currentFlow.collectAsState()
    val profileStoreState by SmartInstallerProfilesStore.state.collectAsState()
    val history by SmartInstallerProfilesStore.history.collectAsState()
    val installState by SmartInstallerEngine.installState.collectAsState()
    val discoveryState by AutoSelectionEngine.discoveryState.collectAsState()
    val oneTapManifest by OneTapInstallerEngine.manifest.collectAsState()
    val builtInExts by DeveloperSetupManager.builtInExtensions.collectAsState()
    val csState by ExtensionManager.state.collectAsState()

    val supportedEcosystems = remember(context) { SmartInstallerEngine.supportedEcosystems(context) }
    val activeInstallerProfile = remember(profileStoreState) { SmartInstallerProfilesStore.activeProfile() }

    var mode by remember { mutableStateOf(InstallerMode.WIZARD) }
    var showOneTapScreen by remember { mutableStateOf(false) }
    var showManualWizard by remember { mutableStateOf(false) }
    var addingSingleRepoUrl by remember { mutableStateOf<String?>(null) }
    var wizardStage by remember { mutableStateOf(WizardStage.CONFIGURE) }
    var maxReachedStage by remember { mutableStateOf(WizardStage.CONFIGURE) }

    var repos by remember { mutableStateOf<List<SmartRepoItem>>(emptyList()) }
    var loadingRepos by remember { mutableStateOf(false) }
    var addingSelectedRepos by remember { mutableStateOf(false) }
    var loadedExtensionsByRepo by remember { mutableStateOf<Map<String, List<SmartExtensionItem>>>(emptyMap()) }

    // Preserved user selections across wizard stages and dashboard
    var selectedEcosystems by remember { mutableStateOf<Set<SourceEcosystem>>(emptySet()) }
    var selectedRepoUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var approvedRepoUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedIdentities by remember { mutableStateOf<Set<String>>(emptySet()) }
    var manualSelectedIdentities by remember { mutableStateOf<Set<String>>(emptySet()) }
    var manualDeselectedIdentities by remember { mutableStateOf<Set<String>>(emptySet()) }
    var approvedUnknownIdentities by remember { mutableStateOf<Set<String>>(emptySet()) }

    // Filters
    var repoQuery by remember { mutableStateOf("") }
    var repoTrustFilter by remember { mutableStateOf<TrustClassification?>(null) }
    var repoLangFilters by remember { mutableStateOf<Set<String>>(emptySet()) }

    var extQuery by remember { mutableStateOf("") }
    var extLanguageFilters by remember { mutableStateOf<Set<String>>(emptySet()) }
    var extCategoryFilters by remember { mutableStateOf<Set<String>>(emptySet()) }
    var extSafetyFilters by remember { mutableStateOf<Set<SafetyClassification>>(emptySet()) }
    var extRepoFilterUrl by remember { mutableStateOf<String?>(null) }
    var includeUnknownLangFilter by remember { mutableStateOf(false) }

    // Dialogs & jobs
    var inspectingItem by remember { mutableStateOf<SmartExtensionItem?>(null) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var showAddRepoDialog by remember { mutableStateOf(false) }
    var repoToRemove by remember { mutableStateOf<SmartRepoItem?>(null) }
    var discoveryJob by remember { mutableStateOf<Job?>(null) }
    var installJob by remember { mutableStateOf<Job?>(null) }
    var oneTapJob by remember { mutableStateOf<Job?>(null) }
    var installedExtensions by remember { mutableStateOf<List<ManagedInstalledExtension>>(emptyList()) }

    fun navigateToStage(stage: WizardStage) {
        wizardStage = stage
        if (stage.stepIndex > maxReachedStage.stepIndex) {
            maxReachedStage = stage
        }
    }

    fun refreshRepos(force: Boolean = false) {
        scope.launch {
            loadingRepos = true
            repos = SmartInstallerEngine.loadRepositories(context, force = force)
            installedExtensions = SmartInstallerEngine.listInstalledExtensions(context)
            loadingRepos = false
        }
    }

    val repoEvaluations = remember(repos, selectedEcosystems, activeInstallerProfile, repoLangFilters, repoTrustFilter) {
        AutoSelectionEngine.evaluateRepositories(
            repos = repos,
            selectedEcosystems = selectedEcosystems,
            profile = activeInstallerProfile,
            languageFilters = repoLangFilters,
            trustFilter = repoTrustFilter,
        )
    }
    val repoSummary = remember(repoEvaluations) {
        AutoSelectionEngine.buildRepositorySelectionSummary(repoEvaluations)
    }

    fun runAutoSelectRepositories(advance: Boolean) {
        val (_, autoUrls) = AutoSelectionEngine.autoSelectRepositories(
            repos = repos,
            selectedEcosystems = selectedEcosystems,
            profile = activeInstallerProfile,
            languageFilters = repoLangFilters,
            trustFilter = repoTrustFilter,
            includeAlreadyAddedForScan = true,
        )
        selectedRepoUrls = autoUrls
        if (advance) navigateToStage(WizardStage.AUTO_SELECT_REPOS)
    }

    val allLoadedExtensions = remember(loadedExtensionsByRepo) {
        loadedExtensionsByRepo.values.flatten().distinctBy { it.identity }
    }
    val extensionsByIdentity = remember(allLoadedExtensions) {
        allLoadedExtensions.associateBy { it.identity }
    }

    fun recalculateAutoSelectExtensions() {
        val res = AutoSelectionEngine.autoSelectExtensions(
            extensions = allLoadedExtensions,
            profile = activeInstallerProfile,
            selectedEcosystems = selectedEcosystems,
            languageFilters = extLanguageFilters,
            categoryFilters = extCategoryFilters,
            approvedRepoUrls = approvedRepoUrls,
            manualSelectedIdentities = manualSelectedIdentities,
            manualDeselectedIdentities = manualDeselectedIdentities,
        )
        selectedIdentities = res.finalSelectedIdentities
    }

    fun runAutoDiscovery(advanceToSelectOnDone: Boolean, goDirectlyToReview: Boolean = false) {
        if (discoveryJob?.isActive == true) return
        val reposToScan = repos.filter { SmartInstallerEngine.normalizeUrl(it.url) in selectedRepoUrls }
        navigateToStage(WizardStage.DISCOVER_EXTENSIONS)
        discoveryJob = scope.launch {
            val discovered = runCatching {
                AutoSelectionEngine.discoverExtensions(
                    context = context,
                    reposToScan = reposToScan,
                    existingResults = loadedExtensionsByRepo,
                    force = false,
                )
            }.getOrNull()
            if (discovered != null) {
                loadedExtensionsByRepo = discovered
                val flat = discovered.values.flatten().distinctBy { it.identity }
                val res = AutoSelectionEngine.autoSelectExtensions(
                    extensions = flat,
                    profile = activeInstallerProfile,
                    selectedEcosystems = selectedEcosystems,
                    languageFilters = extLanguageFilters,
                    categoryFilters = extCategoryFilters,
                    approvedRepoUrls = approvedRepoUrls,
                    manualSelectedIdentities = manualSelectedIdentities,
                    manualDeselectedIdentities = manualDeselectedIdentities,
                )
                selectedIdentities = res.finalSelectedIdentities
                if (goDirectlyToReview) {
                    navigateToStage(WizardStage.REVIEW)
                } else if (advanceToSelectOnDone && discoveryState.failures.isEmpty()) {
                    navigateToStage(WizardStage.AUTO_SELECT_EXTENSIONS)
                }
            }
        }
    }

    LaunchedEffect(currentProfileId) {
        SmartInstallerProfilesStore.loadForProfile(context, currentProfileId)
        OneTapInstallerEngine.loadSavedManifest(context, currentProfileId)
        refreshRepos(force = false)
    }

    fun startOneTapInstallation(retryOnly: Boolean = false) {
        if (oneTapJob?.isActive == true) return
        mode = InstallerMode.WIZARD
        showManualWizard = false
        showOneTapScreen = true
        oneTapJob = scope.launch {
            runCatching {
                if (retryOnly) {
                    OneTapInstallerEngine.retryFailed(context, activeInstallerProfile)
                } else {
                    OneTapInstallerEngine.runOneTapInstall(context, activeInstallerProfile)
                }
            }
            installedExtensions = SmartInstallerEngine.listInstalledExtensions(context)
            repos = SmartInstallerEngine.loadRepositories(context, force = false)
        }
    }

    LaunchedEffect(activeInstallerProfile) {
        selectedEcosystems = activeInstallerProfile.ecosystems.intersect(supportedEcosystems.toSet())
        extLanguageFilters = activeInstallerProfile.preferredLanguages.toSet()
        extCategoryFilters = activeInstallerProfile.categories
    }

    fun runProfileDrivenAutoSetup() {
        runAutoSelectRepositories(advance = false)
        if (!activeInstallerProfile.autoSelectRepositories || !activeInstallerProfile.autoDiscoverExtensions) {
            navigateToStage(WizardStage.AUTO_SELECT_REPOS)
            return
        }
        runAutoDiscovery(
            advanceToSelectOnDone = !activeInstallerProfile.autoSelectExtensions || !activeInstallerProfile.requireReviewBeforeInstall,
            goDirectlyToReview = activeInstallerProfile.autoSelectExtensions && activeInstallerProfile.requireReviewBeforeInstall,
        )
    }

    // Recalculate automatic extension selection when profile or filters change (preserving deliberate manual choices)
    LaunchedEffect(allLoadedExtensions, activeInstallerProfile, selectedEcosystems, extLanguageFilters, extCategoryFilters, approvedRepoUrls) {
        if (allLoadedExtensions.isNotEmpty()) {
            recalculateAutoSelectExtensions()
        }
    }

    val nsfwStrictMode = remember(activeInstallerProfile, currentProfileId) {
        NsfwStrictPolicyEngine.isNsfwStrictModeEnabled(context, activeInstallerProfile)
    }
    val blockedItemsReport by NsfwStrictPolicyEngine.blockedItems.collectAsState()
    var showBlockedReportDialog by remember { mutableStateOf(false) }

    LaunchedEffect(nsfwStrictMode, activeInstallerProfile.id) {
        if (nsfwStrictMode) {
            NsfwStrictPolicyEngine.enforceStrictModeOnInstalled(context)
        }
    }

    val selectedExtensionItems = remember(selectedIdentities, extensionsByIdentity) {
        selectedIdentities.mapNotNull { extensionsByIdentity[it] }
    }
    val reviewSummary = remember(selectedExtensionItems, approvedUnknownIdentities, activeInstallerProfile, nsfwStrictMode) {
        SmartInstallerEngine.buildReviewSummary(
            selectedItems = selectedExtensionItems,
            approvedUnknownIdentities = if (nsfwStrictMode) emptySet() else approvedUnknownIdentities,
            policy = activeInstallerProfile.safetyPolicy,
            includeLimitedCompatibility = activeInstallerProfile.includeLimitedCompatibility,
            nsfwStrictMode = nsfwStrictMode,
        )
    }
    val availableUpdatesCount = remember(builtInExts, csState.installed) {
        ExtensionManager.updatesFrom(builtInExts).size
    }

    fun startInstallation(itemsToInstall: List<SmartExtensionItem>) {
        if (installJob?.isActive == true) return
        mode = InstallerMode.WIZARD
        navigateToStage(WizardStage.INSTALL)
        installJob = scope.launch {
            runCatching {
                SmartInstallerEngine.installSelection(
                    context = context,
                    selectedItems = itemsToInstall,
                    approvedUnknownIdentities = approvedUnknownIdentities,
                    profile = activeInstallerProfile,
                )
            }
            installedExtensions = SmartInstallerEngine.listInstalledExtensions(context)
            repos = SmartInstallerEngine.loadRepositories(context, force = false)
            navigateToStage(WizardStage.RESULTS)
        }
    }

    // Dialogs
    inspectingItem?.let { item ->
        ExtensionInspectorDialog(
            item = item,
            onDismiss = { inspectingItem = null },
            onInstallOrUpdate = {
                inspectingItem = null
                if (item.safety.classification == SafetyClassification.UNKNOWN) {
                    approvedUnknownIdentities = approvedUnknownIdentities + item.identity
                }
                manualSelectedIdentities = manualSelectedIdentities + item.identity
                manualDeselectedIdentities = manualDeselectedIdentities - item.identity
                selectedIdentities = selectedIdentities + item.identity
                startInstallation(listOf(item))
            },
            onToggleEnabled = if (item.ecosystem == SourceEcosystem.CLOUDSTREAM && item.installed) {
                { nextEnabled ->
                    scope.launch {
                        val key = ExtensionManager.state.value.installed.firstOrNull {
                            it.internalName == item.rawId && SmartInstallerEngine.normalizeUrl(it.repoUrl) == SmartInstallerEngine.normalizeUrl(item.repoUrl)
                        }?.key ?: return@launch
                        ExtensionManager.setEnabled(context, key, nextEnabled)
                        installedExtensions = SmartInstallerEngine.listInstalledExtensions(context)
                        inspectingItem = null
                    }
                }
            } else null,
            onUninstall = {
                scope.launch {
                    val managed = installedExtensions.firstOrNull { it.identity == item.identity }
                    if (managed != null) {
                        SmartInstallerEngine.uninstallExtension(context, managed)
                        installedExtensions = SmartInstallerEngine.listInstalledExtensions(context)
                        AppMessages.success(context, "Uninstalled ${item.name}")
                    }
                    inspectingItem = null
                }
            },
            onViewRepository = {
                repoQuery = item.repoName
                inspectingItem = null
                mode = InstallerMode.WIZARD
                navigateToStage(WizardStage.AUTO_SELECT_REPOS)
            },
            onRecheckMetadata = {
                repos.firstOrNull { SmartInstallerEngine.normalizeUrl(it.url) == SmartInstallerEngine.normalizeUrl(item.repoUrl) }?.let { r ->
                    scope.launch {
                        SmartInstallerEngine.loadExtensionsForRepo(context, r, force = true).onSuccess { refreshed ->
                            loadedExtensionsByRepo = loadedExtensionsByRepo + (SmartInstallerEngine.normalizeUrl(r.url) to refreshed)
                        }
                    }
                }
                AppMessages.success(context, "Refreshing metadata for ${item.repoName}")
                inspectingItem = null
            },
        )
    }

    if (showBlockedReportDialog) {
        AlertDialog(
            onDismissRequest = { showBlockedReportDialog = false },
            title = { Text("NSFW Strict Mode — Blocked Items", fontWeight = FontWeight.Bold) },
            text = {
                if (blockedItemsReport.isEmpty()) {
                    Text("No blocked repositories or extensions detected.", color = TextSecondary, fontSize = 13.sp)
                } else {
                    LazyColumn(
                        modifier = Modifier.height(300.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(blockedItemsReport, key = { "${it.kind}:${it.identity}" }) { b ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(BrandCoral.copy(alpha = 0.08f))
                                    .border(1.dp, BrandCoral.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text("${b.name} (${b.kind})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text("Status: ${b.status} · ${b.classification.label}", color = BrandCoral, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text("Reason: ${b.reason}", color = TextSecondary, fontSize = 11.sp)
                                Text("Source: ${b.source}", color = TextTertiary, fontSize = 11.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBlockedReportDialog = false }) {
                    Text("Close")
                }
            },
        )
    }

    if (showProfileDialog) {
        ProfileManagerDialog(
            profiles = profileStoreState.profiles,
            activeProfileId = activeInstallerProfile.id,
            defaultProfileId = profileStoreState.defaultProfileId,
            supportedEcosystems = supportedEcosystems,
            onDismiss = { showProfileDialog = false },
            onSelectProfile = { SmartInstallerProfilesStore.selectActiveProfile(context, it, currentProfileId) },
            onSetDefault = { SmartInstallerProfilesStore.setDefaultProfile(context, it, currentProfileId) },
            onSaveCustom = { SmartInstallerProfilesStore.saveCustomProfile(context, it, currentProfileId) },
            onDuplicate = { SmartInstallerProfilesStore.duplicateProfile(context, it, appProfileId = currentProfileId) },
            onDelete = { SmartInstallerProfilesStore.deleteCustomProfile(context, it, currentProfileId) },
        )
    }

    if (showAddRepoDialog) {
        AddRepositoryDialog(
            onDismiss = { showAddRepoDialog = false },
            onAdd = { url ->
                showAddRepoDialog = false
                scope.launch {
                    MySourcesStore.addSource(context, url).fold(
                        onSuccess = {
                            AppMessages.success(context, "Added ${it.name}")
                            refreshRepos(force = false)
                        },
                        onFailure = { AppMessages.error(context, it.message ?: "Could not add repository") },
                    )
                }
            },
        )
    }

    repoToRemove?.let { repo ->
        RemoveRepositoryConfirmDialog(
            repoName = repo.name,
            warningText = SmartInstallerEngine.repoRemovalWarning(repo.url, repo.ecosystem),
            onDismiss = { repoToRemove = null },
            onConfirm = {
                val target = repo
                repoToRemove = null
                scope.launch {
                    SmartInstallerEngine.removeRepositorySafely(context, target.url, target.ecosystem)
                    loadedExtensionsByRepo = loadedExtensionsByRepo - SmartInstallerEngine.normalizeUrl(target.url)
                    refreshRepos(force = false)
                    AppMessages.success(context, "Removed repository ${target.name}")
                }
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("smart_installer_workspace"),
    ) {
        // Top bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = BrandGold, modifier = Modifier.size(18.dp))
                Column(Modifier.weight(1f)) {
                    Text("Smart Installer 3.0", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(
                        "Profile: ${activeInstallerProfile.name} · ${activeInstallerProfile.adultContentPolicy.label}",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(onClick = { showProfileDialog = true }, modifier = Modifier.testTag("smart_profile_btn")) {
                    Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Profile", fontSize = 12.sp)
                }
                TextButton(onClick = onOpenLegacyTools, modifier = Modifier.testTag("smart_legacy_tools_btn")) {
                    Text("Tools", color = BrandGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(
                    selected = mode == InstallerMode.WIZARD,
                    onClick = {
                        mode = InstallerMode.WIZARD
                        showManualWizard = false
                    },
                    label = { Text("Setup") },
                    leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp)) },
                    modifier = Modifier.testTag("smart_mode_wizard"),
                )
                FilterChip(
                    selected = mode == InstallerMode.REPOSITORIES,
                    onClick = { mode = InstallerMode.REPOSITORIES },
                    label = { Text("Add Repos") },
                    leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp)) },
                    modifier = Modifier.testTag("smart_mode_repos"),
                )
                FilterChip(
                    selected = mode == InstallerMode.INSTALLED,
                    onClick = {
                        installedExtensions = SmartInstallerEngine.listInstalledExtensions(context)
                        mode = InstallerMode.INSTALLED
                    },
                    label = { Text("Installed (${installedExtensions.size})") },
                    leadingIcon = { Icon(Icons.Default.Extension, contentDescription = null, modifier = Modifier.size(14.dp)) },
                    modifier = Modifier.testTag("smart_mode_installed"),
                )
                FilterChip(
                    selected = mode == InstallerMode.DASHBOARD,
                    onClick = { mode = InstallerMode.DASHBOARD },
                    label = { Text("Advanced") },
                    leadingIcon = { Icon(Icons.Default.Dashboard, contentDescription = null, modifier = Modifier.size(14.dp)) },
                    modifier = Modifier.testTag("smart_mode_dashboard"),
                )
            }

            if (nsfwStrictMode) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(BrandCoral.copy(alpha = 0.14f))
                        .border(1.dp, BrandCoral.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(10.dp)
                        .testTag("nsfw_strict_mode_banner"),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Security, contentDescription = null, tint = BrandCoral, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = NsfwStrictPolicyEngine.STRICT_MODE_BANNER_TITLE,
                            color = BrandCoral,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { showBlockedReportDialog = true },
                            modifier = Modifier.testTag("nsfw_blocked_report_btn"),
                        ) {
                            Text("Blocked (${blockedItemsReport.size})", color = BrandGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text(
                        text = NsfwStrictPolicyEngine.STRICT_MODE_BANNER_SUBTITLE,
                        color = TextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                    )
                }
            }

            if (mode == InstallerMode.WIZARD && showManualWizard) {
                WizardStepper(
                    currentStage = wizardStage,
                    maxReachedStage = maxReachedStage,
                    onStageClick = { wizardStage = it },
                )
            }
        }

        when (mode) {
            InstallerMode.WIZARD -> if (!showManualWizard) {
                if (showOneTapScreen || oneTapManifest.isRunning) {
                    OneTapAnimatedInstallView(
                        manifest = oneTapManifest,
                        onCancel = { oneTapJob?.cancel() },
                        onRetryFailed = { startOneTapInstallation(retryOnly = true) },
                        onDone = {
                            showOneTapScreen = false
                            OneTapInstallerEngine.clearManifest()
                        },
                        onManageInstalled = {
                            showOneTapScreen = false
                            installedExtensions = SmartInstallerEngine.listInstalledExtensions(context)
                            mode = InstallerMode.INSTALLED
                        },
                        onOpenAdvancedDashboard = {
                            showOneTapScreen = false
                            mode = InstallerMode.DASHBOARD
                        },
                    )
                } else {
                    SimpleProfileSetupHome(
                        profiles = profileStoreState.profiles,
                        activeProfile = activeInstallerProfile,
                        loadingRepos = loadingRepos,
                        hasSavedIncompleteRun = oneTapManifest.repos.isNotEmpty() && !oneTapManifest.canShowFinalSuccess && oneTapManifest.phase != OneTapRunPhase.IDLE,
                        onSelectProfile = { SmartInstallerProfilesStore.selectActiveProfile(context, it, currentProfileId) },
                        onCreateOrEditProfile = { showProfileDialog = true },
                        onOneTapInstall = { startOneTapInstallation(retryOnly = false) },
                        onResumePreviousRun = { startOneTapInstallation(retryOnly = true) },
                        onAddMoreRepositories = { mode = InstallerMode.REPOSITORIES },
                        onOpenAdvancedDashboard = { mode = InstallerMode.DASHBOARD },
                    )
                }
            } else when (wizardStage) {
                WizardStage.CONFIGURE -> Step1Configure(
                    supportedEcosystems = supportedEcosystems,
                    selectedEcosystems = selectedEcosystems,
                    profiles = profileStoreState.profiles,
                    activeProfile = activeInstallerProfile,
                    reposCount = repos.size,
                    loadingRepos = loadingRepos,
                    onToggleEcosystem = { eco ->
                        selectedEcosystems = if (eco in selectedEcosystems) selectedEcosystems - eco else selectedEcosystems + eco
                    },
                    onSelectAllEcosystems = { selectedEcosystems = supportedEcosystems.toSet() },
                    onClearEcosystems = { selectedEcosystems = emptySet() },
                    onSelectProfile = { SmartInstallerProfilesStore.selectActiveProfile(context, it, currentProfileId) },
                    onOpenProfileManager = { showProfileDialog = true },
                    onAutoSelectRepos = { runAutoSelectRepositories(advance = true) },
                    onOneTapAutoSetup = { runProfileDrivenAutoSetup() },
                )

                WizardStage.AUTO_SELECT_REPOS -> Step2AutoRepositories(
                    summary = repoSummary,
                    selectedRepoUrls = selectedRepoUrls,
                    approvedRepoUrls = approvedRepoUrls,
                    supportedEcosystems = supportedEcosystems,
                    selectedEcosystems = selectedEcosystems,
                    repoQuery = repoQuery,
                    onRepoQueryChange = { repoQuery = it },
                    repoTrustFilter = repoTrustFilter,
                    onRepoTrustFilterChange = { repoTrustFilter = it },
                    addingSelectedRepos = addingSelectedRepos,
                    onToggleRepo = { url, checked ->
                        val norm = SmartInstallerEngine.normalizeUrl(url)
                        selectedRepoUrls = if (checked) selectedRepoUrls + norm else selectedRepoUrls - norm
                    },
                    onApproveReviewRepo = { url ->
                        val norm = SmartInstallerEngine.normalizeUrl(url)
                        approvedRepoUrls = approvedRepoUrls + norm
                        selectedRepoUrls = selectedRepoUrls + norm
                    },
                    onAutoSelectEligible = { runAutoSelectRepositories(advance = false) },
                    onDeselectAll = { selectedRepoUrls = emptySet() },
                    onSelectByEcosystem = { eco ->
                        val urls = repoEvaluations
                            .filter { it.repo.ecosystem == eco && (it.category == RepoEligibilityCategory.AUTO_SELECTED || it.category == RepoEligibilityCategory.ALREADY_ADDED) }
                            .map { SmartInstallerEngine.normalizeUrl(it.repo.url) }
                        selectedRepoUrls = selectedRepoUrls + urls
                    },
                    onSelectByLanguage = { lang ->
                        val urls = repoEvaluations
                            .filter { lang in it.repo.languages && (it.category == RepoEligibilityCategory.AUTO_SELECTED || it.category == RepoEligibilityCategory.ALREADY_ADDED) }
                            .map { SmartInstallerEngine.normalizeUrl(it.repo.url) }
                        selectedRepoUrls = selectedRepoUrls + urls
                    },
                    onAddManualUrl = { showAddRepoDialog = true },
                    onConfirmAddSelectedRepos = {
                        scope.launch {
                            addingSelectedRepos = true
                            val toAdd = repos.filter { SmartInstallerEngine.normalizeUrl(it.url) in selectedRepoUrls && !it.isAdded }
                            var added = 0
                            toAdd.forEach { r ->
                                MySourcesStore.addSource(context, r.url, r.directoryRepo).onSuccess { added++ }
                            }
                            addingSelectedRepos = false
                            refreshRepos(force = false)
                            AppMessages.success(context, "Added $added of ${toAdd.size} repositories")
                        }
                    },
                    onRemoveRepo = { repoToRemove = it },
                    onBack = { navigateToStage(WizardStage.CONFIGURE) },
                    onScanSelected = { runAutoDiscovery(advanceToSelectOnDone = true) },
                )

                WizardStage.DISCOVER_EXTENSIONS -> Step3DiscoverExtensions(
                    state = discoveryState,
                    onCancel = { discoveryJob?.cancel() },
                    onRetryFailed = {
                        discoveryJob = scope.launch {
                            loadedExtensionsByRepo = AutoSelectionEngine.retryFailedDiscovery(
                                context = context,
                                allRepos = repos,
                                existingResults = loadedExtensionsByRepo,
                            )
                            recalculateAutoSelectExtensions()
                        }
                    },
                    onBack = { navigateToStage(WizardStage.AUTO_SELECT_REPOS) },
                    onAutoSelectExtensions = {
                        recalculateAutoSelectExtensions()
                        navigateToStage(WizardStage.AUTO_SELECT_EXTENSIONS)
                    },
                )

                WizardStage.AUTO_SELECT_EXTENSIONS -> Step4AutoSelectExtensions(
                    extensions = allLoadedExtensions,
                    selectedEcosystems = selectedEcosystems,
                    selectedIdentities = selectedIdentities,
                    approvedUnknownIdentities = approvedUnknownIdentities,
                    extQuery = extQuery,
                    onExtQueryChange = { extQuery = it },
                    extLanguageFilters = extLanguageFilters,
                    onExtLanguageFiltersChange = { extLanguageFilters = it },
                    includeUnknownLang = includeUnknownLangFilter,
                    onIncludeUnknownLangChange = { includeUnknownLangFilter = it },
                    extCategoryFilters = extCategoryFilters,
                    onExtCategoryFiltersChange = { extCategoryFilters = it },
                    extSafetyFilters = extSafetyFilters,
                    onExtSafetyFiltersChange = { extSafetyFilters = it },
                    extRepoFilterUrl = extRepoFilterUrl,
                    onExtRepoFilterUrlChange = { extRepoFilterUrl = it },
                    prioritizeIndianRegional = activeInstallerProfile.prioritizeIndianRegional,
                    onToggleSelect = { id, checked ->
                        if (checked) {
                            manualSelectedIdentities = manualSelectedIdentities + id
                            manualDeselectedIdentities = manualDeselectedIdentities - id
                            selectedIdentities = selectedIdentities + id
                        } else {
                            manualDeselectedIdentities = manualDeselectedIdentities + id
                            manualSelectedIdentities = manualSelectedIdentities - id
                            selectedIdentities = selectedIdentities - id
                        }
                    },
                    onAutoSelectSafe = {
                        manualSelectedIdentities = emptySet()
                        manualDeselectedIdentities = emptySet()
                        recalculateAutoSelectExtensions()
                    },
                    onSelectByIds = { ids ->
                        manualSelectedIdentities = manualSelectedIdentities + ids
                        manualDeselectedIdentities = manualDeselectedIdentities - ids
                        selectedIdentities = selectedIdentities + ids
                    },
                    onDeselectAll = {
                        manualSelectedIdentities = emptySet()
                        manualDeselectedIdentities = allLoadedExtensions.map { it.identity }.toSet()
                        selectedIdentities = emptySet()
                    },
                    onToggleUnknownApprove = { id, approved ->
                        approvedUnknownIdentities = if (approved) approvedUnknownIdentities + id else approvedUnknownIdentities - id
                    },
                    onInspect = { inspectingItem = it },
                    onBack = { navigateToStage(WizardStage.DISCOVER_EXTENSIONS) },
                    onReview = { navigateToStage(WizardStage.REVIEW) },
                )

                WizardStage.REVIEW -> Step5FinalReview(
                    profileName = activeInstallerProfile.name,
                    safetyPolicy = activeInstallerProfile.safetyPolicy,
                    repoEvaluatedCount = repoEvaluations.size,
                    selectedReposCount = selectedRepoUrls.size,
                    reviewReposCount = repoSummary.requiresReview.size,
                    discoveredCount = allLoadedExtensions.size,
                    discoveryFailuresCount = discoveryState.failedCount,
                    review = reviewSummary,
                    approvedUnknownIdentities = approvedUnknownIdentities,
                    onToggleUnknownApprove = { id, approved ->
                        approvedUnknownIdentities = if (approved) approvedUnknownIdentities + id else approvedUnknownIdentities - id
                    },
                    onRemoveFromSelection = { id ->
                        manualDeselectedIdentities = manualDeselectedIdentities + id
                        manualSelectedIdentities = manualSelectedIdentities - id
                        selectedIdentities = selectedIdentities - id
                    },
                    onInspect = { inspectingItem = it },
                    onBack = { navigateToStage(WizardStage.AUTO_SELECT_EXTENSIONS) },
                    onConfirmInstall = { startInstallation(reviewSummary.selected) },
                )

                WizardStage.INSTALL -> Step6InstallProgress(
                    state = installState,
                    onCancel = { installJob?.cancel() },
                )

                WizardStage.RESULTS -> Step7Results(
                    state = installState,
                    onRetryFailed = {
                        val failedItems = installState.items
                            .filter { it.status == InstallItemStatus.FAILED }
                            .mapNotNull { extensionsByIdentity[it.identity] }
                        if (failedItems.isNotEmpty()) startInstallation(failedItems)
                    },
                    onReviewPending = { navigateToStage(WizardStage.REVIEW) },
                    onReturnDashboard = { mode = InstallerMode.DASHBOARD },
                )
            }

            InstallerMode.REPOSITORIES -> AddMoreRepositoriesView(
                repos = repos,
                supportedEcosystems = supportedEcosystems,
                addingRepoUrl = addingSingleRepoUrl,
                loadedExtensionsByRepo = loadedExtensionsByRepo,
                onAddRepo = { repo ->
                    val norm = SmartInstallerEngine.normalizeUrl(repo.url)
                    scope.launch {
                        addingSingleRepoUrl = norm
                        MySourcesStore.addSource(context, repo.url, repo.directoryRepo).fold(
                            onSuccess = {
                                AppMessages.success(context, "Added ${it.name}")
                                refreshRepos(force = false)
                            },
                            onFailure = { AppMessages.error(context, it.message ?: "Could not add repository") },
                        )
                        addingSingleRepoUrl = null
                    }
                },
                onAddManualUrl = { showAddRepoDialog = true },
                onLoadRepoExtensions = { repo ->
                    scope.launch {
                        SmartInstallerEngine.loadExtensionsForRepo(context, repo, force = false).onSuccess { list ->
                            loadedExtensionsByRepo = loadedExtensionsByRepo + (SmartInstallerEngine.normalizeUrl(repo.url) to list)
                        }
                    }
                },
                onInstallExtension = { ext ->
                    scope.launch {
                        SmartInstallerEngine.routeInstallToManager(context, ext).fold(
                            onSuccess = {
                                AppMessages.success(context, "Installed ${ext.name}")
                                installedExtensions = SmartInstallerEngine.listInstalledExtensions(context)
                                repos.firstOrNull { SmartInstallerEngine.normalizeUrl(it.url) == SmartInstallerEngine.normalizeUrl(ext.repoUrl) }?.let { r ->
                                    SmartInstallerEngine.loadExtensionsForRepo(context, r, force = true).onSuccess { refreshed ->
                                        loadedExtensionsByRepo = loadedExtensionsByRepo + (SmartInstallerEngine.normalizeUrl(r.url) to refreshed)
                                    }
                                }
                            },
                            onFailure = { AppMessages.error(context, it.message ?: "Failed to install ${ext.name}") },
                        )
                    }
                },
                onRemoveRepo = { repoToRemove = it },
            )

            InstallerMode.DASHBOARD -> AdvancedDashboardView(
                installedCount = installedExtensions.size,
                pendingReviewCount = reviewSummary.requiresReview.size,
                availableUpdatesCount = availableUpdatesCount,
                loadedExtensionsCount = allLoadedExtensions.size,
                selectedCount = reviewSummary.approvedToInstall.size,
                history = history,
                repos = repos,
                extensions = allLoadedExtensions,
                selectedIdentities = selectedIdentities,
                approvedUnknownIdentities = approvedUnknownIdentities,
                extQuery = extQuery,
                onExtQueryChange = { extQuery = it },
                onAutoSetup = {
                    startOneTapInstallation(retryOnly = false)
                },
                onOpenWizard = {
                    showManualWizard = true
                    mode = InstallerMode.WIZARD
                    navigateToStage(WizardStage.AUTO_SELECT_REPOS)
                },
                onOpenReview = {
                    showManualWizard = true
                    mode = InstallerMode.WIZARD
                    navigateToStage(WizardStage.REVIEW)
                },
                onToggleSelect = { id, checked ->
                    if (checked) {
                        manualSelectedIdentities = manualSelectedIdentities + id
                        manualDeselectedIdentities = manualDeselectedIdentities - id
                        selectedIdentities = selectedIdentities + id
                    } else {
                        manualDeselectedIdentities = manualDeselectedIdentities + id
                        manualSelectedIdentities = manualSelectedIdentities - id
                        selectedIdentities = selectedIdentities - id
                    }
                },
                onToggleUnknownApprove = { id, approved ->
                    approvedUnknownIdentities = if (approved) approvedUnknownIdentities + id else approvedUnknownIdentities - id
                },
                onInspect = { inspectingItem = it },
            )

            InstallerMode.INSTALLED -> InstalledManagementView(
                installed = installedExtensions,
                addedRepos = repos.filter { it.isAdded },
                onToggleEnabled = { item, enabled ->
                    scope.launch {
                        SmartInstallerEngine.toggleExtensionEnabled(context, item, enabled)
                        installedExtensions = SmartInstallerEngine.listInstalledExtensions(context)
                    }
                },
                onUpdate = { item ->
                    scope.launch {
                        val csExt = ExtensionManager.state.value.installed.firstOrNull { it.key == item.rawId }
                        if (csExt != null) {
                            val res = DeveloperSetupManager.updateSingle(context, csExt)
                            if (res.success) AppMessages.success(context, "${item.name} updated")
                            else AppMessages.error(context, res.error ?: "Update failed")
                            installedExtensions = SmartInstallerEngine.listInstalledExtensions(context)
                        }
                    }
                },
                onUninstall = { item ->
                    scope.launch {
                        SmartInstallerEngine.uninstallExtension(context, item)
                        installedExtensions = SmartInstallerEngine.listInstalledExtensions(context)
                        AppMessages.success(context, "Uninstalled ${item.name}")
                    }
                },
                onRemoveRepo = { repoToRemove = it },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Step1Configure(
    supportedEcosystems: List<SourceEcosystem>,
    selectedEcosystems: Set<SourceEcosystem>,
    profiles: List<com.shintopc.cinova.developer.installer.InstallerProfile>,
    activeProfile: com.shintopc.cinova.developer.installer.InstallerProfile,
    reposCount: Int,
    loadingRepos: Boolean,
    onToggleEcosystem: (SourceEcosystem) -> Unit,
    onSelectAllEcosystems: () -> Unit,
    onClearEcosystems: () -> Unit,
    onSelectProfile: (String) -> Unit,
    onOpenProfileManager: () -> Unit,
    onAutoSelectRepos: () -> Unit,
    onOneTapAutoSetup: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item("step1_profile") {
                Text("Step 1 · Profile-Driven Auto Setup", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    "Select a saved Profile and run Auto Setup — CINOVA applies your country, languages, ecosystems, categories, and safety rules automatically ($reposCount repos indexed).",
                    color = TextSecondary,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Saved Profiles", color = BrandGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    TextButton(onClick = onOpenProfileManager) {
                        Text("Create / Edit Profiles", color = BrandGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    profiles.forEach { p ->
                        FilterChip(
                            selected = p.id == activeProfile.id,
                            onClick = { onSelectProfile(p.id) },
                            label = { Text(p.name) },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(GlassFill)
                        .border(1.dp, BrandGold.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("Active Profile: ${activeProfile.name}", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    if (activeProfile.description.isNotBlank()) {
                        Text(activeProfile.description, color = TextSecondary, fontSize = 11.sp)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        StatusPillBadge("Country: ${activeProfile.countryCode}", TextPrimary)
                        StatusPillBadge(activeProfile.regionalPriority.label, BrandGold)
                        StatusPillBadge(activeProfile.adultContentPolicy.label, SpotifyGreen)
                        StatusPillBadge(
                            if (activeProfile.ecosystems.isEmpty()) "All Ecosystems" else "${activeProfile.ecosystems.size} Ecosystems",
                            TextSecondary,
                        )
                        StatusPillBadge(
                            if (activeProfile.categories.isEmpty()) "All Categories" else "${activeProfile.categories.size} Categories",
                            TextSecondary,
                        )
                    }
                    Text(
                        "Languages: ${
                            if (activeProfile.preferredLanguages.isEmpty()) "All"
                            else activeProfile.preferredLanguages.joinToString(", ") { it.uppercase() }
                        }",
                        color = TextSecondary,
                        fontSize = 11.sp,
                    )
                }
            }
            item("step1_eco_hdr") {
                Text("Override Target Ecosystems (optional · empty = all supported)", color = BrandGold, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    OutlinedButton(onClick = onSelectAllEcosystems) { Text("Select All", fontSize = 12.sp) }
                    OutlinedButton(onClick = onClearEcosystems) { Text("All Supported (Clear)", fontSize = 12.sp) }
                }
            }
            items(supportedEcosystems, key = { it.name }) { eco ->
                val selected = eco in selectedEcosystems
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) BrandGold.copy(alpha = 0.14f) else GlassFill)
                        .border(1.dp, if (selected) BrandGold else Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                        .clickable { onToggleEcosystem(eco) }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(eco.label, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    CompatibilityBadge(eco.defaultCompatibility)
                }
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onAutoSelectRepos,
                enabled = !loadingRepos && reposCount > 0,
                modifier = Modifier.testTag("auto_select_repos_btn"),
            ) {
                Text("Auto Select Repositories", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            Button(
                onClick = onOneTapAutoSetup,
                enabled = !loadingRepos && reposCount > 0,
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                modifier = Modifier.testTag("one_tap_auto_setup_btn"),
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("One-Tap Auto Setup", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Step2AutoRepositories(
    summary: RepoSelectionSummary,
    selectedRepoUrls: Set<String>,
    approvedRepoUrls: Set<String>,
    supportedEcosystems: List<SourceEcosystem>,
    selectedEcosystems: Set<SourceEcosystem>,
    repoQuery: String,
    onRepoQueryChange: (String) -> Unit,
    repoTrustFilter: TrustClassification?,
    onRepoTrustFilterChange: (TrustClassification?) -> Unit,
    addingSelectedRepos: Boolean,
    onToggleRepo: (String, Boolean) -> Unit,
    onApproveReviewRepo: (String) -> Unit,
    onAutoSelectEligible: () -> Unit,
    onDeselectAll: () -> Unit,
    onSelectByEcosystem: (SourceEcosystem) -> Unit,
    onSelectByLanguage: (String) -> Unit,
    onAddManualUrl: () -> Unit,
    onConfirmAddSelectedRepos: () -> Unit,
    onRemoveRepo: (SmartRepoItem) -> Unit,
    onBack: () -> Unit,
    onScanSelected: () -> Unit,
) {
    val q = repoQuery.trim().lowercase()
    fun filterList(list: List<RepoEvaluation>) = list.filter { ev ->
        q.isEmpty() || ev.repo.name.lowercase().contains(q) || ev.repo.developer.lowercase().contains(q)
    }

    val unaddedSelectedCount = remember(summary, selectedRepoUrls) {
        summary.evaluations.count { !it.repo.isAdded && SmartInstallerEngine.normalizeUrl(it.repo.url) in selectedRepoUrls }
    }
    val sections = listOf(
        Triple(RepoEligibilityCategory.AUTO_SELECTED, SpotifyGreen, filterList(summary.autoSelected)),
        Triple(RepoEligibilityCategory.ALREADY_ADDED, TextPrimary, filterList(summary.alreadyAdded)),
        Triple(RepoEligibilityCategory.REQUIRES_REVIEW, BrandGold, filterList(summary.requiresReview)),
        Triple(RepoEligibilityCategory.EXCLUDED, TextSecondary, filterList(summary.excluded)),
        Triple(RepoEligibilityCategory.INCOMPATIBLE, BrandCoral, filterList(summary.incompatible)),
        Triple(RepoEligibilityCategory.UNAVAILABLE, BrandCoral, filterList(summary.unavailable)),
    )

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("step2_hdr") {
                Text("Step 2 · Auto-Evaluated Repositories (${selectedRepoUrls.size} selected)", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    StatusPillBadge("Auto Selected: ${summary.autoSelected.size}", SpotifyGreen)
                    StatusPillBadge("Review: ${summary.requiresReview.size}", BrandGold)
                    StatusPillBadge("Already Added: ${summary.alreadyAdded.size}", TextPrimary)
                    StatusPillBadge("Excluded: ${summary.excluded.size}", TextSecondary)
                    StatusPillBadge("Incompatible: ${summary.incompatible.size}", BrandCoral)
                    StatusPillBadge("Unavailable: ${summary.unavailable.size}", BrandCoral)
                }
                OutlinedTextField(
                    value = repoQuery,
                    onValueChange = onRepoQueryChange,
                    label = { Text("Search repositories") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(onClick = onAutoSelectEligible) { Text("Auto Select Eligible", fontSize = 11.sp) }
                    OutlinedButton(onClick = onDeselectAll) { Text("Deselect All", fontSize = 11.sp) }
                    OutlinedButton(onClick = onAddManualUrl) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add URL", fontSize = 11.sp)
                    }
                    if (unaddedSelectedCount > 0) {
                        OutlinedButton(onClick = onConfirmAddSelectedRepos, enabled = !addingSelectedRepos) {
                            Text(if (addingSelectedRepos) "Adding…" else "Save $unaddedSelectedCount Repos", fontSize = 11.sp, color = SpotifyGreen)
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("ml", "en", "ta", "hi").forEach { lang ->
                        FilterChip(selected = false, onClick = { onSelectByLanguage(lang) }, label = { Text("+ ${lang.uppercase()}") })
                    }
                    supportedEcosystems.filter { selectedEcosystems.isEmpty() || it in selectedEcosystems }.take(5).forEach { eco ->
                        FilterChip(selected = false, onClick = { onSelectByEcosystem(eco) }, label = { Text("+ ${eco.badge}") })
                    }
                    listOf(TrustClassification.OFFICIAL, TrustClassification.COMMUNITY).forEach { t ->
                        FilterChip(
                            selected = repoTrustFilter == t,
                            onClick = { onRepoTrustFilterChange(if (repoTrustFilter == t) null else t) },
                            label = { Text(t.label) },
                        )
                    }
                }
            }

            sections.forEach { (cat, color, list) ->
                if (list.isNotEmpty()) {
                    item("repo_sec_${cat.name}") {
                        Text("${cat.label} (${list.size})", color = color, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                    items(list, key = { "eval_${cat.name}_${SmartInstallerEngine.normalizeUrl(it.repo.url)}" }) { ev ->
                        val norm = SmartInstallerEngine.normalizeUrl(ev.repo.url)
                        val checked = norm in selectedRepoUrls
                        val selectable = cat != RepoEligibilityCategory.INCOMPATIBLE && cat != RepoEligibilityCategory.UNAVAILABLE
                        RepoEvaluationRow(
                            evaluation = ev,
                            checked = checked,
                            selectable = selectable,
                            approvedReview = norm in approvedRepoUrls,
                            onToggle = { onToggleRepo(ev.repo.url, it) },
                            onApproveReview = { onApproveReviewRepo(ev.repo.url) },
                            onRemove = if (ev.repo.isAdded) ({ onRemoveRepo(ev.repo) }) else null,
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            OutlinedButton(onClick = onBack) { Text("Back") }
            Button(
                onClick = onScanSelected,
                enabled = selectedRepoUrls.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                modifier = Modifier.testTag("scan_selected_repos_btn"),
            ) {
                Text("Scan Selected (${selectedRepoUrls.size})", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun RepoEvaluationRow(
    evaluation: RepoEvaluation,
    checked: Boolean,
    selectable: Boolean,
    approvedReview: Boolean,
    onToggle: (Boolean) -> Unit,
    onApproveReview: () -> Unit,
    onRemove: (() -> Unit)?,
) {
    val repo = evaluation.repo
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(GlassFill)
            .border(1.dp, if (checked) BrandGold.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.06f), RoundedCornerShape(12.dp))
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, enabled = selectable, onCheckedChange = onToggle)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(repo.name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                TrustBadge(repo.trust)
                CompatibilityBadge(repo.compatibility)
            }
            Text("${repo.ecosystem.label} · ${evaluation.reason}", color = TextSecondary, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (evaluation.category == RepoEligibilityCategory.REQUIRES_REVIEW && !approvedReview) {
            TextButton(onClick = onApproveReview) {
                Text("Approve", color = BrandGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.DeleteOutline, contentDescription = "Remove repo", tint = BrandCoral, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Step3DiscoverExtensions(
    state: DiscoveryProgressState,
    onCancel: () -> Unit,
    onRetryFailed: () -> Unit,
    onBack: () -> Unit,
    onAutoSelectExtensions: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item("disc_progress") {
                Text(
                    when {
                        state.inProgress -> "Step 3 · Discovering Extensions…"
                        state.cancelled -> "Step 3 · Discovery Cancelled (Partial Results Preserved)"
                        else -> "Step 3 · Extension Discovery Complete"
                    },
                    color = BrandGold,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { state.fraction },
                    color = SpotifyGreen,
                    trackColor = GlassFill,
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Repositories: ${state.completedRepos} / ${state.totalRepos} · Remaining: ${state.remainingRepos}",
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                state.currentRepoName?.let {
                    Text("Currently scanning: $it", color = BrandGold, fontSize = 12.sp)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                    StatusPillBadge("Discovered: ${state.discoveredCount} extensions", SpotifyGreen)
                    StatusPillBadge("Failed repos: ${state.failedCount}", if (state.failedCount > 0) BrandCoral else TextSecondary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    if (state.inProgress) {
                        OutlinedButton(onClick = onCancel) { Text("Cancel Scan", color = BrandCoral) }
                    }
                    if (!state.inProgress && state.failedCount > 0) {
                        OutlinedButton(onClick = onRetryFailed) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Retry Failed (${state.failedCount})")
                        }
                    }
                }
            }
            if (state.failures.isNotEmpty()) {
                item("disc_fail_hdr") {
                    Text("Failed Repositories (${state.failures.size})", color = BrandCoral, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                items(state.failures, key = { "fail_${it.repoUrl}" }) { f ->
                    ResultRow(f.repoName, "${f.ecosystem.label} · ${f.error}", "FAILED", BrandCoral)
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            OutlinedButton(onClick = onBack, enabled = !state.inProgress) { Text("Back") }
            Button(
                onClick = onAutoSelectExtensions,
                enabled = !state.inProgress && state.discoveredCount > 0,
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                modifier = Modifier.testTag("auto_select_safe_exts_btn"),
            ) {
                Text("Auto Select SAFE Extensions (${state.discoveredCount})", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Step4AutoSelectExtensions(
    extensions: List<SmartExtensionItem>,
    selectedEcosystems: Set<SourceEcosystem>,
    selectedIdentities: Set<String>,
    approvedUnknownIdentities: Set<String>,
    extQuery: String,
    onExtQueryChange: (String) -> Unit,
    extLanguageFilters: Set<String>,
    onExtLanguageFiltersChange: (Set<String>) -> Unit,
    includeUnknownLang: Boolean,
    onIncludeUnknownLangChange: (Boolean) -> Unit,
    extCategoryFilters: Set<String>,
    onExtCategoryFiltersChange: (Set<String>) -> Unit,
    extSafetyFilters: Set<SafetyClassification>,
    onExtSafetyFiltersChange: (Set<SafetyClassification>) -> Unit,
    extRepoFilterUrl: String?,
    onExtRepoFilterUrlChange: (String?) -> Unit,
    prioritizeIndianRegional: Boolean,
    onToggleSelect: (String, Boolean) -> Unit,
    onAutoSelectSafe: () -> Unit,
    onSelectByIds: (Set<String>) -> Unit,
    onDeselectAll: () -> Unit,
    onToggleUnknownApprove: (String, Boolean) -> Unit,
    onInspect: (SmartExtensionItem) -> Unit,
    onBack: () -> Unit,
    onReview: () -> Unit,
) {
    val availableLanguages = remember(extensions) {
        (listOf("ml", "en", "ta", "hi") + extensions.map { it.normalizedLanguage }.filter { it.isNotBlank() }).distinct()
    }
    val availableCategories = remember(extensions) {
        extensions.flatMap { it.categories }.distinct().sorted()
    }
    val availableRepos = remember(extensions) {
        extensions.map { SmartInstallerEngine.normalizeUrl(it.repoUrl) to it.repoName }.distinctBy { it.first }
    }

    val filtered = remember(
        extensions, selectedEcosystems, extQuery, extLanguageFilters, includeUnknownLang, extCategoryFilters, extSafetyFilters, extRepoFilterUrl, prioritizeIndianRegional,
    ) {
        val q = extQuery.trim().lowercase()
        extensions.filter { item ->
            val ecoOk = selectedEcosystems.isEmpty() || item.ecosystem in selectedEcosystems
            val repoOk = extRepoFilterUrl == null || SmartInstallerEngine.normalizeUrl(item.repoUrl) == extRepoFilterUrl
            val queryOk = q.isEmpty() || item.name.lowercase().contains(q) || item.repoName.lowercase().contains(q)
            val langOk = when {
                extLanguageFilters.isEmpty() && !includeUnknownLang -> true
                item.isUnknownLanguage -> includeUnknownLang
                else -> item.normalizedLanguage in extLanguageFilters
            }
            val catOk = extCategoryFilters.isEmpty() ||
                InstallerCatalogs.matchesExtensionCategories(extCategoryFilters, item.categories, item.safety.classification)
            val safetyOk = extSafetyFilters.isEmpty() || item.safety.classification in extSafetyFilters
            ecoOk && repoOk && queryOk && langOk && catOk && safetyOk
        }.let { list ->
            if (prioritizeIndianRegional) {
                list.sortedWith(
                    compareByDescending<SmartExtensionItem> { it.regionalTags.isNotEmpty() || it.normalizedLanguage in SafetyClassifier.INDIAN_PRIORITY_LANGUAGES }
                        .thenBy { it.name.lowercase() },
                )
            } else {
                list.sortedBy { it.name.lowercase() }
            }
        }
    }

    val eligible = remember(filtered) { filtered.filter { it.isEligibleForAutoSelect } }
    val requiresReview = remember(filtered) { filtered.filter { it.isCompatible && (!it.installed || it.updateAvailable) && it.safety.classification == SafetyClassification.UNKNOWN } }
    val adultOrNsfw = remember(filtered) { filtered.filter { it.isCompatible && (!it.installed || it.updateAvailable) && (it.safety.classification == SafetyClassification.EIGHTEEN_PLUS || it.safety.classification == SafetyClassification.NSFW) } }
    val alreadyInstalled = remember(filtered) { filtered.filter { it.installed && !it.updateAvailable } }
    val incompatible = remember(filtered) { filtered.filter { !it.isCompatible } }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("step4_hdr") {
                Text("Step 4 · Extension Selection (${selectedIdentities.size} selected)", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    "Eligible SAFE extensions are auto-selected. UNKNOWN, 18+, NSFW, and incompatible items are never auto-selected.",
                    color = TextSecondary,
                    fontSize = 11.sp,
                )
                OutlinedTextField(
                    value = extQuery,
                    onValueChange = onExtQueryChange,
                    label = { Text("Search extensions") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(onClick = onAutoSelectSafe) { Text("Auto Select SAFE", fontSize = 11.sp, color = SpotifyGreen) }
                    OutlinedButton(onClick = { onSelectByIds(eligible.map { it.identity }.toSet()) }) { Text("Select Filtered SAFE (${eligible.size})", fontSize = 11.sp) }
                    OutlinedButton(onClick = onDeselectAll) { Text("Deselect All", fontSize = 11.sp) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(
                        selected = extLanguageFilters.isEmpty() && !includeUnknownLang,
                        onClick = { onExtLanguageFiltersChange(emptySet()); onIncludeUnknownLangChange(false) },
                        label = { Text("All Langs") },
                    )
                    availableLanguages.forEach { lang ->
                        val sel = lang in extLanguageFilters
                        FilterChip(
                            selected = sel,
                            onClick = { onExtLanguageFiltersChange(if (sel) extLanguageFilters - lang else extLanguageFilters + lang) },
                            label = { Text(lang.uppercase()) },
                        )
                    }
                    FilterChip(selected = includeUnknownLang, onClick = { onIncludeUnknownLangChange(!includeUnknownLang) }, label = { Text("Unknown Lang") })
                }
                if (availableCategories.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        availableCategories.take(8).forEach { cat ->
                            val sel = cat in extCategoryFilters
                            FilterChip(
                                selected = sel,
                                onClick = { onExtCategoryFiltersChange(if (sel) extCategoryFilters - cat else extCategoryFilters + cat) },
                                label = { Text(cat) },
                            )
                        }
                    }
                }
                if (availableRepos.size > 1) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(selected = extRepoFilterUrl == null, onClick = { onExtRepoFilterUrlChange(null) }, label = { Text("All Repos") })
                        availableRepos.take(6).forEach { (url, name) ->
                            FilterChip(
                                selected = extRepoFilterUrl == url,
                                onClick = { onExtRepoFilterUrlChange(if (extRepoFilterUrl == url) null else url) },
                                label = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SafetyClassification.entries.forEach { sc ->
                        val sel = sc in extSafetyFilters
                        FilterChip(
                            selected = sel,
                            onClick = { onExtSafetyFiltersChange(if (sel) extSafetyFilters - sc else extSafetyFilters + sc) },
                            label = { Text(sc.label) },
                        )
                    }
                }
            }

            if (eligible.isNotEmpty()) {
                item("hdr_elig") { Text("Eligible SAFE (${eligible.size})", color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                items(eligible, key = { "elig_${it.identity}" }) { item ->
                    SmartExtensionRow(
                        item = item,
                        selected = item.identity in selectedIdentities,
                        unknownApproved = false,
                        onToggleSelect = { onToggleSelect(item.identity, it) },
                        onToggleUnknownApprove = {},
                        onInspect = { onInspect(item) },
                    )
                }
            }
            if (requiresReview.isNotEmpty()) {
                item("hdr_rev") { Text("Requires Manual Review — UNKNOWN (${requiresReview.size})", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                items(requiresReview, key = { "rev_${it.identity}" }) { item ->
                    SmartExtensionRow(
                        item = item,
                        selected = item.identity in selectedIdentities,
                        unknownApproved = item.identity in approvedUnknownIdentities,
                        onToggleSelect = { onToggleSelect(item.identity, it) },
                        onToggleUnknownApprove = { onToggleUnknownApprove(item.identity, it) },
                        onInspect = { onInspect(item) },
                    )
                }
            }
            if (adultOrNsfw.isNotEmpty()) {
                item("hdr_adult") { Text("Excluded 18+ / NSFW (${adultOrNsfw.size})", color = BrandCoral, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                items(adultOrNsfw, key = { "ad_${it.identity}" }) { item ->
                    SmartExtensionRow(item, item.identity in selectedIdentities, false, { onToggleSelect(item.identity, it) }, {}, { onInspect(item) })
                }
            }
            if (alreadyInstalled.isNotEmpty()) {
                item("hdr_inst") { Text("Already Installed (${alreadyInstalled.size})", color = TextSecondary, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                items(alreadyInstalled, key = { "inst_${it.identity}" }) { item ->
                    SmartExtensionRow(item, false, false, { _ -> }, {}, { onInspect(item) })
                }
            }
            if (incompatible.isNotEmpty()) {
                item("hdr_inc") { Text("Incompatible (${incompatible.size})", color = BrandCoral, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                items(incompatible, key = { "inc_${it.identity}" }) { item ->
                    SmartExtensionRow(item, false, false, { _ -> }, {}, { onInspect(item) })
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            OutlinedButton(onClick = onBack) { Text("Back") }
            Button(
                onClick = onReview,
                enabled = selectedIdentities.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent),
                modifier = Modifier.testTag("wizard_next_to_review"),
            ) {
                Text("Review Selection (${selectedIdentities.size})", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Step5FinalReview(
    profileName: String,
    safetyPolicy: com.shintopc.cinova.developer.installer.SafetyPolicy,
    repoEvaluatedCount: Int,
    selectedReposCount: Int,
    reviewReposCount: Int,
    discoveredCount: Int,
    discoveryFailuresCount: Int,
    review: com.shintopc.cinova.developer.installer.ReviewSummary,
    approvedUnknownIdentities: Set<String>,
    onToggleUnknownApprove: (String, Boolean) -> Unit,
    onRemoveFromSelection: (String) -> Unit,
    onInspect: (SmartExtensionItem) -> Unit,
    onBack: () -> Unit,
    onConfirmInstall: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("step5_summary") {
                Text("Step 5 · Final Review Before Installation", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    "Policy: $profileName (${safetyPolicy.label}). Explicit confirmation is required before installation.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                    StatusPillBadge("Repos Evaluated: $repoEvaluatedCount", TextPrimary)
                    StatusPillBadge("Selected Repos: $selectedReposCount", SpotifyGreen)
                    StatusPillBadge("Repos Review: $reviewReposCount", BrandGold)
                    StatusPillBadge("Discovered: $discoveredCount", TextPrimary)
                    StatusPillBadge("Eligible SAFE: ${review.eligibleSafe.size}", SpotifyGreen)
                    StatusPillBadge("Selected: ${review.selected.size}", BrandGold)
                    StatusPillBadge("Already Installed: ${review.alreadyInstalled.size}", TextSecondary)
                    StatusPillBadge("Updates Available: ${review.updatesAvailable.size}", SpotifyGreen)
                    StatusPillBadge("Excluded 18+: ${review.excluded18Plus.size}", BrandCoral)
                    StatusPillBadge("Excluded NSFW: ${review.excludedNsfw.size}", BrandCoral)
                    StatusPillBadge("UNKNOWN: ${review.requiresReview.size}", Color(0xFF64B5F6))
                    StatusPillBadge("Incompatible: ${review.incompatible.size}", BrandCoral)
                    StatusPillBadge("Failed Scans: $discoveryFailuresCount", if (discoveryFailuresCount > 0) BrandCoral else TextSecondary)
                }
            }
            if (review.requiresReview.isNotEmpty()) {
                val strictActive = NsfwStrictPolicyEngine.isNsfwStrictModeEnabled()
                item("rev_unk") { Text("UNKNOWN — Manual Review Required (${review.requiresReview.size})", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                items(review.requiresReview, key = { "r_unk_${it.identity}" }) { item ->
                    ReviewLineCard(
                        item = item,
                        actionLabel = if (strictActive) "Blocked" else if (item.identity in approvedUnknownIdentities) "Revoke" else "Approve",
                        actionColor = if (strictActive) BrandCoral else BrandGold,
                        onAction = {
                            if (!strictActive) {
                                onToggleUnknownApprove(item.identity, item.identity !in approvedUnknownIdentities)
                            }
                        },
                        onRemove = { onRemoveFromSelection(item.identity) },
                        onInspect = { onInspect(item) },
                    )
                }
            }
            if (review.approvedToInstall.isNotEmpty()) {
                item("rev_ok") { Text("Ready to Install (${review.approvedToInstall.size})", color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                items(review.approvedToInstall, key = { "r_ok_${it.identity}" }) { item ->
                    ReviewLineCard(item, "Remove", BrandCoral, { onRemoveFromSelection(item.identity) }, null, { onInspect(item) })
                }
            }
            val excluded = review.excluded18Plus + review.excludedNsfw + review.incompatible + review.alreadyInstalled
            if (excluded.isNotEmpty()) {
                item("rev_exc") { Text("Excluded / Skipped (${excluded.size})", color = BrandCoral, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                items(excluded, key = { "r_exc_${it.identity}" }) { item ->
                    ReviewLineCard(item, "Remove", TextSecondary, { onRemoveFromSelection(item.identity) }, null, { onInspect(item) })
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            OutlinedButton(onClick = onBack) { Text("Back") }
            Button(
                onClick = onConfirmInstall,
                enabled = review.approvedToInstall.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                modifier = Modifier.testTag("wizard_confirm_install_btn"),
            ) {
                Text("Install Selected (${review.approvedToInstall.size})", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ReviewLineCard(
    item: SmartExtensionItem,
    actionLabel: String,
    actionColor: Color,
    onAction: () -> Unit,
    onRemove: (() -> Unit)?,
    onInspect: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(GlassFill)
            .clickable { onInspect() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(item.name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                SafetyBadge(item.safety.classification)
            }
            Text("${item.ecosystem.label} · ${item.repoName} · ${item.safety.reason}", color = TextTertiary, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = onAction) { Text(actionLabel, color = actionColor, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        if (onRemove != null) {
            IconButton(onClick = onRemove, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Remove", tint = TextSecondary, modifier = Modifier.size(14.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Step6InstallProgress(
    state: com.shintopc.cinova.developer.installer.SmartInstallState,
    onCancel: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("inst_prog") {
            Text("Step 6 · Installing Extensions", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { state.fraction },
                color = SpotifyGreen,
                trackColor = GlassFill,
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
            )
            Spacer(Modifier.height(6.dp))
            Text("Overall: ${state.completedCount} / ${state.total}", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            state.currentEcosystem?.let { eco ->
                Text("Ecosystem: ${eco.label} · Repo: ${state.currentRepoName.orEmpty()} · Extension: ${state.currentExtensionName.orEmpty()}", color = BrandGold, fontSize = 12.sp)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                StatusPillBadge("Installed: ${state.installedCount}", SpotifyGreen)
                StatusPillBadge("Skipped: ${state.skippedCount}", TextSecondary)
                StatusPillBadge("Incompatible: ${state.incompatibleCount}", BrandGold)
                StatusPillBadge("Failed: ${state.failedCount}", BrandCoral)
            }
            if (state.inProgress) {
                OutlinedButton(onClick = onCancel, modifier = Modifier.padding(top = 8.dp)) {
                    Text("Cancel Installation", color = BrandCoral)
                }
            }
        }
        items(state.perEcosystem.entries.toList(), key = { "eco_p_${it.key.name}" }) { (eco, prog) ->
            Column(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(GlassFill).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("${eco.label} (${prog.completed}/${prog.total})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                LinearProgressIndicator(progress = { prog.fraction }, color = BrandGold, trackColor = Color.Black.copy(alpha = 0.25f), modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)))
                Text("Installed: ${prog.installedCount} · Skipped: ${prog.skippedCount} · Failed: ${prog.failedCount}", color = TextSecondary, fontSize = 11.sp)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Step7Results(
    state: com.shintopc.cinova.developer.installer.SmartInstallState,
    onRetryFailed: () -> Unit,
    onReviewPending: () -> Unit,
    onReturnDashboard: () -> Unit,
) {
    val succeeded = remember(state.items) { state.items.filter { it.status == InstallItemStatus.INSTALLED } }
    val failed = remember(state.items) { state.items.filter { it.status == InstallItemStatus.FAILED } }
    val skipped = remember(state.items) { state.items.filter { it.status == InstallItemStatus.SKIPPED || it.status == InstallItemStatus.INCOMPATIBLE } }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item("res_hdr") {
                Text(if (state.cancelled) "Step 7 · Installation Cancelled" else "Step 7 · Installation Results", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                    StatusPillBadge("Installed: ${succeeded.size}", SpotifyGreen)
                    StatusPillBadge("Failed: ${failed.size}", BrandCoral)
                    StatusPillBadge("Skipped / Incompatible: ${skipped.size}", TextSecondary)
                }
            }
            if (failed.isNotEmpty()) {
                item("r_fail_h") { Text("Failed Installations (${failed.size})", color = BrandCoral, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                items(failed, key = { "rf_${it.identity}" }) { item ->
                    ResultRow(item.name, "${item.ecosystem.label} · ${item.message ?: "Error"}", "FAILED", BrandCoral)
                }
            }
            if (succeeded.isNotEmpty()) {
                item("r_ok_h") { Text("Successfully Installed (${succeeded.size})", color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                items(succeeded, key = { "ro_${it.identity}" }) { item ->
                    ResultRow(item.name, "${item.ecosystem.label} · ${item.repoName}", "INSTALLED", SpotifyGreen)
                }
            }
            if (skipped.isNotEmpty()) {
                item("r_sk_h") { Text("Skipped / Incompatible (${skipped.size})", color = TextSecondary, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                items(skipped, key = { "rs_${it.identity}" }) { item ->
                    ResultRow(item.name, "${item.ecosystem.label} · ${item.message ?: "Skipped"}", item.status.name, TextSecondary)
                }
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (failed.isNotEmpty()) {
                Button(onClick = onRetryFailed, colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent)) {
                    Text("Retry Failed (${failed.size})", fontWeight = FontWeight.Bold)
                }
            }
            OutlinedButton(onClick = onReviewPending) { Text("Review Selection") }
            Button(onClick = onReturnDashboard, colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent)) {
                Text("Return to Dashboard", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ResultRow(name: String, detail: String, status: String, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(GlassFill).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = TextTertiary, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        StatusPillBadge(status, color)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdvancedDashboardView(
    installedCount: Int,
    pendingReviewCount: Int,
    availableUpdatesCount: Int,
    loadedExtensionsCount: Int,
    selectedCount: Int,
    history: List<com.shintopc.cinova.developer.installer.InstallHistoryEntry>,
    repos: List<SmartRepoItem>,
    extensions: List<SmartExtensionItem>,
    selectedIdentities: Set<String>,
    approvedUnknownIdentities: Set<String>,
    extQuery: String,
    onExtQueryChange: (String) -> Unit,
    onAutoSetup: () -> Unit,
    onOpenWizard: () -> Unit,
    onOpenReview: () -> Unit,
    onToggleSelect: (String, Boolean) -> Unit,
    onToggleUnknownApprove: (String, Boolean) -> Unit,
    onInspect: (SmartExtensionItem) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("dash_overview") {
            Column(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(GlassFill).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Advanced Dashboard", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPillBadge("Installed: $installedCount", SpotifyGreen)
                    StatusPillBadge("Pending Review: $pendingReviewCount", BrandGold)
                    StatusPillBadge("Updates: $availableUpdatesCount", BrandGold)
                    StatusPillBadge("Discovered: $loadedExtensionsCount", TextSecondary)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = onAutoSetup, colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent)) {
                        Text("One-Tap Auto Setup", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = onOpenWizard) {
                        Text("Repos (${repos.size})", fontSize = 12.sp)
                    }
                    if (selectedCount > 0) {
                        Button(onClick = onOpenReview, colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent)) {
                            Text("Review & Install ($selectedCount)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        if (extensions.isNotEmpty()) {
            item("dash_search") {
                OutlinedTextField(
                    value = extQuery,
                    onValueChange = onExtQueryChange,
                    label = { Text("Filter discovered extensions") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val q = extQuery.trim().lowercase()
            val shown = extensions.filter { q.isEmpty() || it.name.lowercase().contains(q) }.take(60)
            items(shown, key = { "dash_${it.identity}" }) { item ->
                SmartExtensionRow(
                    item = item,
                    selected = item.identity in selectedIdentities,
                    unknownApproved = item.identity in approvedUnknownIdentities,
                    onToggleSelect = { onToggleSelect(item.identity, it) },
                    onToggleUnknownApprove = { onToggleUnknownApprove(item.identity, it) },
                    onInspect = { onInspect(item) },
                )
            }
        }
        if (history.isNotEmpty()) {
            item("dash_hist_hdr") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.History, contentDescription = null, tint = BrandGold, modifier = Modifier.size(16.dp))
                    Text("Recent Installation History", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
            items(history.take(10), key = { "hist_${it.id}" }) { h ->
                ResultRow(
                    name = "Installed ${h.installedCount}/${h.total} (${h.ecosystems.joinToString(", ") { it.label }.ifBlank { "None" }})",
                    detail = "Skipped: ${h.skippedCount} · Failed: ${h.failedCount}" + (if (h.cancelled) " · Cancelled" else ""),
                    status = if (h.failedCount == 0 && !h.cancelled) "OK" else "PARTIAL",
                    color = if (h.failedCount == 0 && !h.cancelled) SpotifyGreen else BrandGold,
                )
            }
        }
    }
}

@Composable
private fun InstalledManagementView(
    installed: List<ManagedInstalledExtension>,
    addedRepos: List<SmartRepoItem>,
    onToggleEnabled: (ManagedInstalledExtension, Boolean) -> Unit,
    onUpdate: (ManagedInstalledExtension) -> Unit,
    onUninstall: (ManagedInstalledExtension) -> Unit,
    onRemoveRepo: (SmartRepoItem) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item("inst_hdr") {
            Text("Installed Extensions (${installed.size})", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text("Uninstalling an extension never removes its repository. Repository removal is a separate action below.", color = TextSecondary, fontSize = 11.sp)
        }
        if (installed.isEmpty()) {
            item("inst_empty") { Text("No extensions installed in this profile.", color = TextTertiary, fontSize = 12.sp) }
        } else {
            items(installed, key = { "managed_${it.identity}" }) { item ->
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(GlassFill).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${item.ecosystem.label} · ${item.repoName} · ${item.version}", color = TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (item.supportsEnableToggle && item.enabled != null) {
                            Switch(checked = item.enabled, onCheckedChange = { onToggleEnabled(item, it) })
                        }
                    }
                    item.statusNote?.let { Text(it, color = BrandCoral, fontSize = 11.sp) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CompatibilityBadge(item.compatibility)
                        if (item.updateAvailable) {
                            OutlinedButton(onClick = { onUpdate(item) }) { Text("Update ${item.latestVersion.orEmpty()}", color = BrandGold, fontSize = 11.sp) }
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { onUninstall(item) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = BrandCoral, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Uninstall", color = BrandCoral, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        if (addedRepos.isNotEmpty()) {
            item("repos_rm_hdr") {
                Text("Added Repositories (${addedRepos.size})", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            }
            items(addedRepos, key = { "rm_repo_${SmartInstallerEngine.normalizeUrl(it.url)}" }) { repo ->
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(GlassFill).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(repo.name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${repo.ecosystem.label} · ${repo.installedCount} installed", color = TextSecondary, fontSize = 11.sp)
                    }
                    TextButton(onClick = { onRemoveRepo(repo) }) {
                        Text("Remove Repo", color = BrandCoral, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
