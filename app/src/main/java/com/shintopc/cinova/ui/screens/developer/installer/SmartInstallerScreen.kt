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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import com.shintopc.cinova.developer.installer.InstallItemStatus
import com.shintopc.cinova.developer.installer.InstallerMode
import com.shintopc.cinova.developer.installer.ManagedInstalledExtension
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
    val builtInExts by DeveloperSetupManager.builtInExtensions.collectAsState()
    val csState by ExtensionManager.state.collectAsState()

    val supportedEcosystems = remember(context) { SmartInstallerEngine.supportedEcosystems(context) }
    val activeInstallerProfile = remember(profileStoreState) { SmartInstallerProfilesStore.activeProfile() }

    var mode by remember { mutableStateOf(InstallerMode.WIZARD) }
    var wizardStage by remember { mutableStateOf(WizardStage.SELECT_ECOSYSTEMS) }
    var maxReachedStage by remember { mutableStateOf(WizardStage.SELECT_ECOSYSTEMS) }

    var repos by remember { mutableStateOf<List<SmartRepoItem>>(emptyList()) }
    var loadingRepos by remember { mutableStateOf(false) }
    var addingRepoUrl by remember { mutableStateOf<String?>(null) }
    var loadingRepoUrl by remember { mutableStateOf<String?>(null) }
    var loadedExtensionsByRepo by remember { mutableStateOf<Map<String, List<SmartExtensionItem>>>(emptyMap()) }
    var repoLoadErrors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    // Preserved user selections across wizard stages and dashboard
    var selectedEcosystems by remember { mutableStateOf<Set<SourceEcosystem>>(emptySet()) }
    var selectedIdentities by remember { mutableStateOf<Set<String>>(emptySet()) }
    var approvedUnknownIdentities by remember { mutableStateOf<Set<String>>(emptySet()) }

    // Filters
    var repoQuery by remember { mutableStateOf("") }
    var repoAddedOnly by remember { mutableStateOf(false) }
    var repoCompatFilter by remember { mutableStateOf<Compatibility?>(null) }
    var repoTrustFilter by remember { mutableStateOf<TrustClassification?>(null) }
    var repoLangFilter by remember { mutableStateOf<String?>(null) }

    var extQuery by remember { mutableStateOf("") }
    var extLanguageFilters by remember { mutableStateOf<Set<String>>(emptySet()) }
    var extCategoryFilters by remember { mutableStateOf<Set<String>>(emptySet()) }
    var extSafetyFilters by remember { mutableStateOf<Set<SafetyClassification>>(emptySet()) }
    var includeUnknownLangFilter by remember { mutableStateOf(false) }

    // Dialogs & jobs
    var inspectingItem by remember { mutableStateOf<SmartExtensionItem?>(null) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var showAddRepoDialog by remember { mutableStateOf(false) }
    var repoToRemove by remember { mutableStateOf<SmartRepoItem?>(null) }
    var installJob by remember { mutableStateOf<Job?>(null) }
    var installedExtensions by remember { mutableStateOf<List<ManagedInstalledExtension>>(emptyList()) }

    fun refreshRepos(force: Boolean = false) {
        scope.launch {
            loadingRepos = true
            repos = SmartInstallerEngine.loadRepositories(context, force = force)
            installedExtensions = SmartInstallerEngine.listInstalledExtensions(context)
            loadingRepos = false
        }
    }

    fun loadRepoExtensions(repo: SmartRepoItem, force: Boolean = false) {
        scope.launch {
            val key = SmartInstallerEngine.normalizeUrl(repo.url)
            loadingRepoUrl = repo.url
            SmartInstallerEngine.loadExtensionsForRepo(context, repo, force = force).fold(
                onSuccess = { items ->
                    loadedExtensionsByRepo = loadedExtensionsByRepo + (key to items)
                    repoLoadErrors = repoLoadErrors - key
                },
                onFailure = { err ->
                    repoLoadErrors = repoLoadErrors + (key to (err.message ?: "Failed to load repository"))
                },
            )
            loadingRepoUrl = null
        }
    }

    fun navigateToStage(stage: WizardStage) {
        wizardStage = stage
        if (stage.stepIndex > maxReachedStage.stepIndex) {
            maxReachedStage = stage
        }
    }

    LaunchedEffect(currentProfileId) {
        SmartInstallerProfilesStore.loadForProfile(context, currentProfileId)
        refreshRepos(force = false)
    }

    LaunchedEffect(activeInstallerProfile.id) {
        if (activeInstallerProfile.ecosystems.isNotEmpty()) {
            selectedEcosystems = activeInstallerProfile.ecosystems.intersect(supportedEcosystems.toSet())
        }
        extLanguageFilters = activeInstallerProfile.preferredLanguages.toSet()
    }

    val allLoadedExtensions = remember(loadedExtensionsByRepo) {
        loadedExtensionsByRepo.values.flatten().distinctBy { it.identity }
    }
    val extensionsByIdentity = remember(allLoadedExtensions) {
        allLoadedExtensions.associateBy { it.identity }
    }
    val selectedExtensionItems = remember(selectedIdentities, extensionsByIdentity) {
        selectedIdentities.mapNotNull { extensionsByIdentity[it] }
    }
    val reviewSummary = remember(
        selectedExtensionItems,
        approvedUnknownIdentities,
        activeInstallerProfile,
    ) {
        SmartInstallerEngine.buildReviewSummary(
            selectedItems = selectedExtensionItems,
            approvedUnknownIdentities = approvedUnknownIdentities,
            policy = activeInstallerProfile.safetyPolicy,
            includeLimitedCompatibility = activeInstallerProfile.includeLimitedCompatibility,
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
            // Refresh loaded extension states
            loadedExtensionsByRepo.keys.forEach { urlKey ->
                repos.firstOrNull { SmartInstallerEngine.normalizeUrl(it.url) == urlKey }?.let { r ->
                    SmartInstallerEngine.loadExtensionsForRepo(context, r, force = false).onSuccess { refreshed ->
                        loadedExtensionsByRepo = loadedExtensionsByRepo + (urlKey to refreshed)
                    }
                }
            }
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
                val approved = if (item.safety.classification == SafetyClassification.UNKNOWN) {
                    approvedUnknownIdentities + item.identity
                } else {
                    approvedUnknownIdentities
                }
                approvedUnknownIdentities = approved
                selectedIdentities = selectedIdentities + item.identity
                startInstallation(listOf(item))
            },
            onToggleEnabled = if (item.ecosystem == SourceEcosystem.CLOUDSTREAM && item.installed) {
                { nextEnabled ->
                    scope.launch {
                        ExtensionManager.setEnabled(context, ExtensionManager.state.value.installed.firstOrNull {
                            it.internalName == item.rawId && SmartInstallerEngine.normalizeUrl(it.repoUrl) == SmartInstallerEngine.normalizeUrl(item.repoUrl)
                        }?.key ?: return@launch, nextEnabled)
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
                navigateToStage(WizardStage.BROWSE_REPOSITORIES)
            },
            onRecheckMetadata = {
                repos.firstOrNull { SmartInstallerEngine.normalizeUrl(it.url) == SmartInstallerEngine.normalizeUrl(item.repoUrl) }?.let { r ->
                    loadRepoExtensions(r, force = true)
                }
                AppMessages.success(context, "Refreshing metadata for ${item.repoName}")
                inspectingItem = null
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
        // Top Smart Installer bar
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
                    Text("Smart Installer", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(
                        "Profile: ${activeInstallerProfile.name} · ${activeInstallerProfile.safetyPolicy.label}",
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

            // Hybrid mode switcher
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = mode == InstallerMode.WIZARD,
                    onClick = { mode = InstallerMode.WIZARD },
                    label = { Text("Wizard") },
                    leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp)) },
                    modifier = Modifier.testTag("smart_mode_wizard"),
                )
                FilterChip(
                    selected = mode == InstallerMode.DASHBOARD,
                    onClick = { mode = InstallerMode.DASHBOARD },
                    label = { Text("Dashboard") },
                    leadingIcon = { Icon(Icons.Default.Dashboard, contentDescription = null, modifier = Modifier.size(14.dp)) },
                    modifier = Modifier.testTag("smart_mode_dashboard"),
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
            }

            if (mode == InstallerMode.WIZARD) {
                WizardStepper(
                    currentStage = wizardStage,
                    maxReachedStage = maxReachedStage,
                    onStageClick = { wizardStage = it },
                )
            }
        }

        when (mode) {
            InstallerMode.WIZARD -> {
                when (wizardStage) {
                    WizardStage.SELECT_ECOSYSTEMS -> WizardEcosystemsStep(
                        supportedEcosystems = supportedEcosystems,
                        selectedEcosystems = selectedEcosystems,
                        repos = repos,
                        onToggleEcosystem = { eco ->
                            selectedEcosystems = if (eco in selectedEcosystems) selectedEcosystems - eco else selectedEcosystems + eco
                        },
                        onSelectAll = { selectedEcosystems = supportedEcosystems.toSet() },
                        onClear = { selectedEcosystems = emptySet() },
                        onNext = { navigateToStage(WizardStage.BROWSE_REPOSITORIES) },
                    )
                    WizardStage.BROWSE_REPOSITORIES -> WizardRepositoriesStep(
                        repos = repos,
                        supportedEcosystems = supportedEcosystems,
                        selectedEcosystems = selectedEcosystems,
                        loadingRepos = loadingRepos,
                        addingRepoUrl = addingRepoUrl,
                        loadingRepoUrl = loadingRepoUrl,
                        loadedRepoKeys = loadedExtensionsByRepo.keys,
                        repoLoadErrors = repoLoadErrors,
                        repoQuery = repoQuery,
                        onRepoQueryChange = { repoQuery = it },
                        repoAddedOnly = repoAddedOnly,
                        onRepoAddedOnlyChange = { repoAddedOnly = it },
                        repoCompatFilter = repoCompatFilter,
                        onRepoCompatFilterChange = { repoCompatFilter = it },
                        repoTrustFilter = repoTrustFilter,
                        onRepoTrustFilterChange = { repoTrustFilter = it },
                        repoLangFilter = repoLangFilter,
                        onRepoLangFilterChange = { repoLangFilter = it },
                        onToggleEcosystemFilter = { eco ->
                            selectedEcosystems = if (eco in selectedEcosystems) selectedEcosystems - eco else selectedEcosystems + eco
                        },
                        onRefresh = { refreshRepos(force = true) },
                        onOpenAddRepo = { showAddRepoDialog = true },
                        onAddRepo = { repo ->
                            scope.launch {
                                addingRepoUrl = repo.url
                                MySourcesStore.addSource(context, repo.url, repo.directoryRepo).fold(
                                    onSuccess = {
                                        AppMessages.success(context, "Added ${repo.name}")
                                        refreshRepos(force = false)
                                    },
                                    onFailure = { AppMessages.error(context, it.message ?: "Failed to add ${repo.name}") },
                                )
                                addingRepoUrl = null
                            }
                        },
                        onLoadExtensions = { loadRepoExtensions(it, force = false) },
                        onRemoveRepo = { repoToRemove = it },
                        onBack = { navigateToStage(WizardStage.SELECT_ECOSYSTEMS) },
                        onNext = { navigateToStage(WizardStage.SELECT_EXTENSIONS) },
                    )
                    WizardStage.SELECT_EXTENSIONS -> WizardExtensionsStep(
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
                        prioritizeIndianRegional = activeInstallerProfile.prioritizeIndianRegional,
                        onToggleSelect = { id, checked ->
                            selectedIdentities = if (checked) selectedIdentities + id else selectedIdentities - id
                        },
                        onSelectAllEligible = { eligibleIds ->
                            selectedIdentities = selectedIdentities + eligibleIds
                        },
                        onDeselectAll = { selectedIdentities = emptySet() },
                        onToggleUnknownApprove = { id, approved ->
                            approvedUnknownIdentities = if (approved) approvedUnknownIdentities + id else approvedUnknownIdentities - id
                        },
                        onInspect = { inspectingItem = it },
                        onBack = { navigateToStage(WizardStage.BROWSE_REPOSITORIES) },
                        onNext = { navigateToStage(WizardStage.REVIEW_SELECTION) },
                    )
                    WizardStage.REVIEW_SELECTION -> WizardReviewStep(
                        profileName = activeInstallerProfile.name,
                        safetyPolicy = activeInstallerProfile.safetyPolicy,
                        review = reviewSummary,
                        approvedUnknownIdentities = approvedUnknownIdentities,
                        onToggleUnknownApprove = { id, approved ->
                            approvedUnknownIdentities = if (approved) approvedUnknownIdentities + id else approvedUnknownIdentities - id
                        },
                        onRemoveFromSelection = { id -> selectedIdentities = selectedIdentities - id },
                        onInspect = { inspectingItem = it },
                        onBack = { navigateToStage(WizardStage.SELECT_EXTENSIONS) },
                        onConfirmInstall = { startInstallation(reviewSummary.selected) },
                    )
                    WizardStage.INSTALL -> WizardInstallProgressStep(
                        state = installState,
                        onCancel = { installJob?.cancel() },
                    )
                    WizardStage.RESULTS -> WizardResultsStep(
                        state = installState,
                        onRetryFailed = {
                            val failedIds = installState.items
                                .filter { it.status == InstallItemStatus.FAILED }
                                .mapNotNull { extensionsByIdentity[it.identity] }
                            if (failedIds.isNotEmpty()) {
                                startInstallation(failedIds)
                            }
                        },
                        onInspectReview = {
                            navigateToStage(WizardStage.REVIEW_SELECTION)
                        },
                        onReturnDashboard = { mode = InstallerMode.DASHBOARD },
                    )
                }
            }

            InstallerMode.DASHBOARD -> {
                AdvancedDashboardView(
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
                    onLoadRepo = { loadRepoExtensions(it, force = false) },
                    onOpenWizard = {
                        mode = InstallerMode.WIZARD
                        navigateToStage(WizardStage.BROWSE_REPOSITORIES)
                    },
                    onOpenReview = {
                        mode = InstallerMode.WIZARD
                        navigateToStage(WizardStage.REVIEW_SELECTION)
                    },
                    onToggleSelect = { id, checked ->
                        selectedIdentities = if (checked) selectedIdentities + id else selectedIdentities - id
                    },
                    onToggleUnknownApprove = { id, approved ->
                        approvedUnknownIdentities = if (approved) approvedUnknownIdentities + id else approvedUnknownIdentities - id
                    },
                    onInspect = { inspectingItem = it },
                )
            }

            InstallerMode.INSTALLED -> {
                InstalledManagementView(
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
}

@Composable
private fun WizardEcosystemsStep(
    supportedEcosystems: List<SourceEcosystem>,
    selectedEcosystems: Set<SourceEcosystem>,
    repos: List<SmartRepoItem>,
    onToggleEcosystem: (SourceEcosystem) -> Unit,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    onNext: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("header") {
                Text("Step 1 · Select Ecosystems", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    "Choose ecosystems to browse. Empty selection shows all supported ecosystems. Unsupported ecosystems are hidden.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    OutlinedButton(onClick = onSelectAll) { Text("Select All", fontSize = 12.sp) }
                    OutlinedButton(onClick = onClear) { Text("Show All (Clear)", fontSize = 12.sp) }
                }
            }
            items(supportedEcosystems, key = { it.name }) { eco ->
                val selected = eco in selectedEcosystems
                val repoCount = repos.count { it.ecosystem == eco }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) BrandGold.copy(alpha = 0.14f) else GlassFill)
                        .border(
                            1.dp,
                            if (selected) BrandGold else Color.White.copy(alpha = 0.08f),
                            RoundedCornerShape(12.dp),
                        )
                        .clickable { onToggleEcosystem(eco) }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(eco.label, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("$repoCount repositories available", color = TextSecondary, fontSize = 11.sp)
                    }
                    CompatibilityBadge(eco.defaultCompatibility)
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            Button(
                onClick = onNext,
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                modifier = Modifier.testTag("wizard_next_to_repos"),
            ) {
                Text("Browse Repositories", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WizardRepositoriesStep(
    repos: List<SmartRepoItem>,
    supportedEcosystems: List<SourceEcosystem>,
    selectedEcosystems: Set<SourceEcosystem>,
    loadingRepos: Boolean,
    addingRepoUrl: String?,
    loadingRepoUrl: String?,
    loadedRepoKeys: Set<String>,
    repoLoadErrors: Map<String, String>,
    repoQuery: String,
    onRepoQueryChange: (String) -> Unit,
    repoAddedOnly: Boolean,
    onRepoAddedOnlyChange: (Boolean) -> Unit,
    repoCompatFilter: Compatibility?,
    onRepoCompatFilterChange: (Compatibility?) -> Unit,
    repoTrustFilter: TrustClassification?,
    onRepoTrustFilterChange: (TrustClassification?) -> Unit,
    repoLangFilter: String?,
    onRepoLangFilterChange: (String?) -> Unit,
    onToggleEcosystemFilter: (SourceEcosystem) -> Unit,
    onRefresh: () -> Unit,
    onOpenAddRepo: () -> Unit,
    onAddRepo: (SmartRepoItem) -> Unit,
    onLoadExtensions: (SmartRepoItem) -> Unit,
    onRemoveRepo: (SmartRepoItem) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
) {
    val filteredRepos = remember(
        repos, selectedEcosystems, repoQuery, repoAddedOnly, repoCompatFilter, repoTrustFilter, repoLangFilter,
    ) {
        val q = repoQuery.trim().lowercase()
        repos.filter { r ->
            (selectedEcosystems.isEmpty() || r.ecosystem in selectedEcosystems) &&
                (!repoAddedOnly || r.isAdded) &&
                (repoCompatFilter == null || r.compatibility == repoCompatFilter) &&
                (repoTrustFilter == null || r.trust == repoTrustFilter) &&
                (repoLangFilter == null || repoLangFilter in r.languages) &&
                (q.isEmpty() || r.name.lowercase().contains(q) || r.developer.lowercase().contains(q) || r.description.lowercase().contains(q))
        }
    }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("repo_controls") {
                Text("Step 2 · Browse Repositories (${filteredRepos.size})", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                OutlinedTextField(
                    value = repoQuery,
                    onValueChange = onRepoQueryChange,
                    label = { Text("Search repositories") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(
                        selected = repoAddedOnly,
                        onClick = { onRepoAddedOnlyChange(!repoAddedOnly) },
                        label = { Text("Added Only") },
                    )
                    Compatibility.entries.filter { it != Compatibility.UNSUPPORTED }.forEach { c ->
                        FilterChip(
                            selected = repoCompatFilter == c,
                            onClick = { onRepoCompatFilterChange(if (repoCompatFilter == c) null else c) },
                            label = { Text(c.label) },
                        )
                    }
                    listOf(TrustClassification.OFFICIAL, TrustClassification.COMMUNITY).forEach { t ->
                        FilterChip(
                            selected = repoTrustFilter == t,
                            onClick = { onRepoTrustFilterChange(if (repoTrustFilter == t) null else t) },
                            label = { Text(t.label) },
                        )
                    }
                    listOf("ml", "en", "ta", "hi").forEach { lang ->
                        FilterChip(
                            selected = repoLangFilter == lang,
                            onClick = { onRepoLangFilterChange(if (repoLangFilter == lang) null else lang) },
                            label = { Text(lang.uppercase()) },
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    supportedEcosystems.forEach { eco ->
                        FilterChip(
                            selected = eco in selectedEcosystems,
                            onClick = { onToggleEcosystemFilter(eco) },
                            label = { Text(eco.badge) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onOpenAddRepo) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add URL", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = onRefresh, enabled = !loadingRepos) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (loadingRepos) "Syncing…" else "Refresh", fontSize = 12.sp)
                    }
                }
            }

            if (filteredRepos.isEmpty()) {
                item("empty_repos") {
                    Text("No repositories match the current filters.", color = TextTertiary, fontSize = 12.sp, modifier = Modifier.padding(vertical = 16.dp))
                }
            } else {
                items(filteredRepos, key = { SmartInstallerEngine.normalizeUrl(it.url) }) { repo ->
                    val key = SmartInstallerEngine.normalizeUrl(repo.url)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SmartRepoCard(
                            repo = repo,
                            isLoaded = key in loadedRepoKeys,
                            isLoading = loadingRepoUrl == repo.url,
                            isAdding = addingRepoUrl == repo.url,
                            onAddRepo = { onAddRepo(repo) },
                            onLoadExtensions = { onLoadExtensions(repo) },
                            onRemoveRepo = { onRemoveRepo(repo) },
                        )
                        repoLoadErrors[key]?.let { err ->
                            Text("Load error: $err", color = BrandCoral, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 4.dp))
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            OutlinedButton(onClick = onBack) { Text("Back") }
            Button(
                onClick = onNext,
                enabled = loadedRepoKeys.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                modifier = Modifier.testTag("wizard_next_to_extensions"),
            ) {
                Text("Select Extensions (${loadedRepoKeys.size} loaded)", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WizardExtensionsStep(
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
    prioritizeIndianRegional: Boolean,
    onToggleSelect: (String, Boolean) -> Unit,
    onSelectAllEligible: (Set<String>) -> Unit,
    onDeselectAll: () -> Unit,
    onToggleUnknownApprove: (String, Boolean) -> Unit,
    onInspect: (SmartExtensionItem) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
) {
    val availableLanguages = remember(extensions) {
        val pinned = listOf("ml", "en", "ta", "hi")
        val found = extensions.map { it.normalizedLanguage }.filter { it.isNotBlank() }.distinct()
        (pinned + found).distinct()
    }
    val availableCategories = remember(extensions) {
        extensions.flatMap { it.categories }.distinct().sorted()
    }

    val filtered = remember(
        extensions, selectedEcosystems, extQuery, extLanguageFilters, includeUnknownLang, extCategoryFilters, extSafetyFilters, prioritizeIndianRegional,
    ) {
        val q = extQuery.trim().lowercase()
        extensions.filter { item ->
            val ecoOk = selectedEcosystems.isEmpty() || item.ecosystem in selectedEcosystems
            val queryOk = q.isEmpty() || item.name.lowercase().contains(q) || item.repoName.lowercase().contains(q)
            val langOk = when {
                extLanguageFilters.isEmpty() && !includeUnknownLang -> true
                item.isUnknownLanguage -> includeUnknownLang
                else -> item.normalizedLanguage in extLanguageFilters
            }
            val catOk = extCategoryFilters.isEmpty() || item.categories.any { it in extCategoryFilters }
            val safetyOk = extSafetyFilters.isEmpty() || item.safety.classification in extSafetyFilters
            ecoOk && queryOk && langOk && catOk && safetyOk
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
    val requiresReview = remember(filtered) { filtered.filter { it.isCompatible && !it.installed && it.safety.classification == SafetyClassification.UNKNOWN } }
    val adultOrNsfw = remember(filtered) { filtered.filter { it.isCompatible && !it.installed && (it.safety.classification == SafetyClassification.EIGHTEEN_PLUS || it.safety.classification == SafetyClassification.NSFW) } }
    val alreadyInstalled = remember(filtered) { filtered.filter { it.installed && !it.updateAvailable } }
    val incompatible = remember(filtered) { filtered.filter { !it.isCompatible } }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("ext_filters") {
                Text("Step 3 · Select Extensions (${filtered.size} shown)", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    "Language metadata is a discovery hint only. UNKNOWN extensions are never auto-selected.",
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
                    FilterChip(
                        selected = extLanguageFilters.isEmpty() && !includeUnknownLang,
                        onClick = {
                            onExtLanguageFiltersChange(emptySet())
                            onIncludeUnknownLangChange(false)
                        },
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
                    FilterChip(
                        selected = includeUnknownLang,
                        onClick = { onIncludeUnknownLangChange(!includeUnknownLang) },
                        label = { Text("Unknown Lang") },
                    )
                }
                if (availableCategories.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        availableCategories.take(10).forEach { cat ->
                            val sel = cat in extCategoryFilters
                            FilterChip(
                                selected = sel,
                                onClick = { onExtCategoryFiltersChange(if (sel) extCategoryFilters - cat else extCategoryFilters + cat) },
                                label = { Text(cat) },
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    OutlinedButton(onClick = { onSelectAllEligible(eligible.map { it.identity }.toSet()) }) {
                        Text("Select Eligible SAFE (${eligible.size})", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = onDeselectAll) {
                        Text("Deselect All", fontSize = 12.sp)
                    }
                }
            }

            if (eligible.isNotEmpty()) {
                item("hdr_eligible") {
                    Text("Eligible SAFE (${eligible.size})", color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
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
                item("hdr_review") {
                    Text("Requires Manual Review — UNKNOWN (${requiresReview.size})", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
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
                item("hdr_adult") {
                    Text("18+ / NSFW (${adultOrNsfw.size})", color = BrandCoral, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                items(adultOrNsfw, key = { "adult_${it.identity}" }) { item ->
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

            if (alreadyInstalled.isNotEmpty()) {
                item("hdr_installed") {
                    Text("Already Installed (${alreadyInstalled.size})", color = TextSecondary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                items(alreadyInstalled, key = { "inst_${it.identity}" }) { item ->
                    SmartExtensionRow(
                        item = item,
                        selected = false,
                        unknownApproved = false,
                        onToggleSelect = { _, -> },
                        onToggleUnknownApprove = {},
                        onInspect = { onInspect(item) },
                    )
                }
            }

            if (incompatible.isNotEmpty()) {
                item("hdr_incompat") {
                    Text("Incompatible (${incompatible.size})", color = BrandCoral, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                items(incompatible, key = { "inc_${it.identity}" }) { item ->
                    SmartExtensionRow(
                        item = item,
                        selected = false,
                        unknownApproved = false,
                        onToggleSelect = { _, -> },
                        onToggleUnknownApprove = {},
                        onInspect = { onInspect(item) },
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            OutlinedButton(onClick = onBack) { Text("Back") }
            Button(
                onClick = onNext,
                enabled = selectedIdentities.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent),
                modifier = Modifier.testTag("wizard_next_to_review"),
            ) {
                Text("Review (${selectedIdentities.size})", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WizardReviewStep(
    profileName: String,
    safetyPolicy: com.shintopc.cinova.developer.installer.SafetyPolicy,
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item("review_summary") {
                Text("Step 4 · Final Review Before Installation", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    "Policy: $profileName (${safetyPolicy.label}). Nothing is installed until you explicitly confirm.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    StatusPillBadge("Selected: ${review.selected.size}", TextPrimary)
                    StatusPillBadge("Eligible SAFE: ${review.eligibleSafe.size}", SpotifyGreen)
                    StatusPillBadge("Needs Review: ${review.requiresReview.size}", BrandGold)
                    StatusPillBadge("Excluded 18+: ${review.excluded18Plus.size}", BrandCoral)
                    StatusPillBadge("Excluded NSFW: ${review.excludedNsfw.size}", BrandCoral)
                    StatusPillBadge("Incompatible: ${review.incompatible.size}", BrandCoral)
                    StatusPillBadge("Already Installed: ${review.alreadyInstalled.size}", TextSecondary)
                    StatusPillBadge("Unknown Metadata: ${review.unknownMetadata.size}", Color(0xFF64B5F6))
                    if (review.duplicatesRemoved > 0) {
                        StatusPillBadge("Duplicates Removed: ${review.duplicatesRemoved}", TextSecondary)
                    }
                }
            }

            if (review.requiresReview.isNotEmpty()) {
                item("rev_unknown_hdr") {
                    Text(
                        "Requires Manual Review (${review.requiresReview.size}) — Approving keeps classification as UNKNOWN",
                        color = BrandGold,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                    )
                }
                items(review.requiresReview, key = { "rev_unk_${it.identity}" }) { item ->
                    ReviewLineCard(
                        item = item,
                        actionLabel = if (item.identity in approvedUnknownIdentities) "Revoke" else "Approve",
                        actionColor = BrandGold,
                        onAction = { onToggleUnknownApprove(item.identity, item.identity !in approvedUnknownIdentities) },
                        onRemove = { onRemoveFromSelection(item.identity) },
                        onInspect = { onInspect(item) },
                    )
                }
            }

            if (review.approvedToInstall.isNotEmpty()) {
                item("rev_approved_hdr") {
                    Text("Ready to Install (${review.approvedToInstall.size})", color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                items(review.approvedToInstall, key = { "rev_app_${it.identity}" }) { item ->
                    ReviewLineCard(
                        item = item,
                        actionLabel = "Remove",
                        actionColor = BrandCoral,
                        onAction = { onRemoveFromSelection(item.identity) },
                        onRemove = null,
                        onInspect = { onInspect(item) },
                    )
                }
            }

            val excluded = review.excluded18Plus + review.excludedNsfw + review.incompatible + review.alreadyInstalled
            if (excluded.isNotEmpty()) {
                item("rev_excl_hdr") {
                    Text("Excluded / Skipped by Policy (${excluded.size})", color = BrandCoral, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                items(excluded, key = { "rev_exc_${it.identity}" }) { item ->
                    ReviewLineCard(
                        item = item,
                        actionLabel = "Remove",
                        actionColor = TextSecondary,
                        onAction = { onRemoveFromSelection(item.identity) },
                        onRemove = null,
                        onInspect = { onInspect(item) },
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            OutlinedButton(onClick = onBack) { Text("Back") }
            Button(
                onClick = onConfirmInstall,
                enabled = review.approvedToInstall.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                modifier = Modifier.testTag("wizard_confirm_install_btn"),
            ) {
                Text("Confirm & Install (${review.approvedToInstall.size})", fontWeight = FontWeight.Bold)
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
        TextButton(onClick = onAction) {
            Text(actionLabel, color = actionColor, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Remove", tint = TextSecondary, modifier = Modifier.size(14.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WizardInstallProgressStep(
    state: com.shintopc.cinova.developer.installer.SmartInstallState,
    onCancel: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("progress_main") {
            Text("Step 5 · Installing Extensions", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { state.fraction },
                color = SpotifyGreen,
                trackColor = GlassFill,
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Overall: ${state.completedCount} / ${state.total}",
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
            )
            state.currentEcosystem?.let { eco ->
                Text(
                    "Ecosystem: ${eco.label} · Repo: ${state.currentRepoName.orEmpty()} · Extension: ${state.currentExtensionName.orEmpty()}",
                    color = BrandGold,
                    fontSize = 12.sp,
                )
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

        items(state.perEcosystem.entries.toList(), key = { "eco_prog_${it.key.name}" }) { (eco, prog) ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(GlassFill)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("${eco.label} (${prog.completed}/${prog.total})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                LinearProgressIndicator(
                    progress = { prog.fraction },
                    color = BrandGold,
                    trackColor = Color.Black.copy(alpha = 0.25f),
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                )
                Text(
                    "Installed: ${prog.installedCount} · Skipped: ${prog.skippedCount} · Failed: ${prog.failedCount}",
                    color = TextSecondary,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WizardResultsStep(
    state: com.shintopc.cinova.developer.installer.SmartInstallState,
    onRetryFailed: () -> Unit,
    onInspectReview: () -> Unit,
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
                Text(
                    if (state.cancelled) "Step 6 · Installation Cancelled" else "Step 6 · Installation Results",
                    color = BrandGold,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                    StatusPillBadge("Installed: ${succeeded.size}", SpotifyGreen)
                    StatusPillBadge("Failed: ${failed.size}", BrandCoral)
                    StatusPillBadge("Skipped: ${skipped.size}", TextSecondary)
                }
            }

            if (failed.isNotEmpty()) {
                item("res_fail_hdr") { Text("Failed Installations (${failed.size})", color = BrandCoral, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                items(failed, key = { "res_fail_${it.identity}" }) { item ->
                    ResultRow(item.name, "${item.ecosystem.label} · ${item.message ?: "Error"}", "FAILED", BrandCoral)
                }
            }

            if (succeeded.isNotEmpty()) {
                item("res_ok_hdr") { Text("Successful Installations (${succeeded.size})", color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                items(succeeded, key = { "res_ok_${it.identity}" }) { item ->
                    ResultRow(item.name, "${item.ecosystem.label} · ${item.repoName}", "INSTALLED", SpotifyGreen)
                }
            }

            if (skipped.isNotEmpty()) {
                item("res_skip_hdr") { Text("Skipped / Review Needed (${skipped.size})", color = TextSecondary, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                items(skipped, key = { "res_skip_${it.identity}" }) { item ->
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
                Button(
                    onClick = onRetryFailed,
                    colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent),
                ) {
                    Text("Retry Failed (${failed.size})", fontWeight = FontWeight.Bold)
                }
            }
            OutlinedButton(onClick = onInspectReview) { Text("Review Pending") }
            Button(
                onClick = onReturnDashboard,
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
            ) {
                Text("Return to Dashboard", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ResultRow(name: String, detail: String, status: String, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(GlassFill)
            .padding(10.dp),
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
    onLoadRepo: (SmartRepoItem) -> Unit,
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
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(GlassFill)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Advanced Dashboard", color = BrandGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPillBadge("Installed: $installedCount", SpotifyGreen)
                    StatusPillBadge("Pending Review: $pendingReviewCount", BrandGold)
                    StatusPillBadge("Updates: $availableUpdatesCount", BrandGold)
                    StatusPillBadge("Loaded Catalog: $loadedExtensionsCount", TextSecondary)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onOpenWizard,
                        colors = ButtonDefaults.buttonColors(containerColor = BrandGold, contentColor = OnAccent),
                    ) {
                        Text("Browse Repos (${repos.size})", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    if (selectedCount > 0) {
                        Button(
                            onClick = onOpenReview,
                            colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = OnAccent),
                        ) {
                            Text("Review & Install ($selectedCount)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        if (extensions.isEmpty()) {
            item("dash_quick_load") {
                Text("Load a repository to filter and select extensions directly:", color = TextSecondary, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    repos.take(8).forEach { repo ->
                        OutlinedButton(onClick = { onLoadRepo(repo) }) {
                            Text(repo.name, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        } else {
            item("dash_search") {
                OutlinedTextField(
                    value = extQuery,
                    onValueChange = onExtQueryChange,
                    label = { Text("Filter loaded extensions") },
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
            Text(
                "Uninstalling an extension never removes its repository. Repository removal is a separate action below.",
                color = TextSecondary,
                fontSize = 11.sp,
            )
        }
        if (installed.isEmpty()) {
            item("inst_empty") {
                Text("No extensions installed in this profile.", color = TextTertiary, fontSize = 12.sp)
            }
        } else {
            items(installed, key = { "managed_${it.identity}" }) { item ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(GlassFill)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${item.ecosystem.label} · ${item.repoName} · ${item.version}",
                                color = TextSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (item.supportsEnableToggle && item.enabled != null) {
                            Switch(
                                checked = item.enabled,
                                onCheckedChange = { onToggleEnabled(item, it) },
                            )
                        }
                    }
                    item.statusNote?.let { note ->
                        Text(note, color = BrandCoral, fontSize = 11.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CompatibilityBadge(item.compatibility)
                        if (item.updateAvailable) {
                            OutlinedButton(onClick = { onUpdate(item) }) {
                                Text("Update ${item.latestVersion.orEmpty()}", color = BrandGold, fontSize = 11.sp)
                            }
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(GlassFill)
                        .padding(10.dp),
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
