/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer.installer

import android.content.Context
import com.shintopc.cinova.FeatureFlags
import com.shintopc.cinova.data.SafeJsonFile
import com.shintopc.cinova.developer.DeveloperMode
import com.shintopc.cinova.developer.DeveloperSetupManager
import com.shintopc.cinova.network.Connectivity
import com.shintopc.cinova.online.ExtensionManager
import com.shintopc.cinova.online.OnlineErrors
import com.shintopc.cinova.online.OnlineRepository
import com.shintopc.cinova.profiles.Profiles
import com.shintopc.cinova.sources.SourceHub
import com.shintopc.cinova.sources.directory.Compatibility
import com.shintopc.cinova.sources.directory.MySourcesStore
import com.shintopc.cinova.sources.directory.SourceEcosystem
import com.shintopc.cinova.sources.directory.SourceUrlSecurity
import com.shintopc.cinova.sources.ecosystem.EcosystemRegistry
import com.shintopc.cinova.sources.ecosystem.HikariAdapter
import com.shintopc.cinova.sources.ecosystem.NuvioAdapter
import com.shintopc.cinova.sources.ecosystem.SkyStreamAdapter
import com.shintopc.cinova.sources.ecosystem.VegaAdapter
import com.shintopc.cinova.sources.ecosystem.ZangetsuAdapter
import com.shintopc.cinova.sources.js.JsSources
import com.shintopc.cinova.sources.stremio.StremioAddons
import com.shintopc.cinova.sources.tachiyomi.TachiyomiExtensions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.UUID

/**
 * Smart Installer 3.0 Profile-Driven One-Tap Installation Engine.
 *
 * Executes a strict two-phase pipeline controlled entirely by [InstallerProfile]:
 * - Preflight validation & complete [InstallationManifest] construction
 * - Phase A: Repository installation through the ecosystem's actual manager
 * - Phase B: Extension discovery, profile filtering, installation, and state verification
 * - Safe transient retry, per-repository failure isolation, persistence, and recovery
 */
object OneTapInstallerEngine {

    private val runMutex = Mutex()
    private val _manifest = MutableStateFlow(InstallationManifest())
    val manifest: StateFlow<InstallationManifest> = _manifest.asStateFlow()

    private const val MAX_TRANSIENT_RETRIES = 1

    /**
     * Separates ecosystem runtime capability, feature-flag availability, and manager availability
     * from individual repository metadata.
     */
    fun inspectEcosystemCapabilities(context: Context): List<EcosystemCapability> =
        SourceEcosystem.entries
            .filter { it != SourceEcosystem.UNSUPPORTED }
            .map { eco ->
                when (eco) {
                    SourceEcosystem.CLOUDSTREAM -> EcosystemCapability(
                        ecosystem = eco,
                        runtimeAvailable = true,
                        featureFlagEnabled = true,
                        managerAvailable = true,
                        discoveryCapable = true,
                        installCapable = true,
                        overallStatus = Compatibility.SUPPORTED,
                        note = "Native CloudStream extension manager ready.",
                    )
                    SourceEcosystem.STREMIO -> EcosystemCapability(
                        ecosystem = eco,
                        runtimeAvailable = true,
                        featureFlagEnabled = true,
                        managerAvailable = true,
                        discoveryCapable = true,
                        installCapable = true,
                        overallStatus = Compatibility.SUPPORTED,
                        note = "Stremio HTTP addon runtime ready.",
                    )
                    SourceEcosystem.MANGAYOMI -> EcosystemCapability(
                        ecosystem = eco,
                        runtimeAvailable = true,
                        featureFlagEnabled = true,
                        managerAvailable = true,
                        discoveryCapable = true,
                        installCapable = true,
                        overallStatus = Compatibility.SUPPORTED,
                        note = "Mangayomi QuickJS runtime ready.",
                    )
                    SourceEcosystem.ANIYOMI, SourceEcosystem.MIHON -> EcosystemCapability(
                        ecosystem = eco,
                        runtimeAvailable = true,
                        featureFlagEnabled = true,
                        managerAvailable = true,
                        discoveryCapable = true,
                        installCapable = true,
                        overallStatus = Compatibility.SUPPORTED,
                        note = "${eco.label} APK extension manager ready.",
                    )
                    SourceEcosystem.SKYSTREAM,
                    SourceEcosystem.VEGA,
                    SourceEcosystem.NUVIO,
                    SourceEcosystem.HIKARI,
                    SourceEcosystem.ZANGETSU,
                    -> {
                        val hub = toHubEcosystem(eco)
                        val adapter = hub?.let { EcosystemRegistry.adapters[it] }
                        val flagOn = adapter != null && FeatureFlags.on(context, adapter.flag)
                        val ready = adapter != null && flagOn
                        EcosystemCapability(
                            ecosystem = eco,
                            runtimeAvailable = adapter != null,
                            featureFlagEnabled = flagOn,
                            managerAvailable = true,
                            discoveryCapable = ready,
                            installCapable = ready,
                            overallStatus = if (ready) Compatibility.SUPPORTED else Compatibility.UNSUPPORTED,
                            note = when {
                                adapter == null -> "${eco.label} runtime adapter is not registered."
                                !flagOn -> "${eco.label} feature flag is disabled in this build."
                                eco == SourceEcosystem.NUVIO -> "Nuvio stream-only QuickJS runtime ready."
                                else -> "${eco.label} QuickJS runtime adapter ready."
                            },
                        )
                    }
                    SourceEcosystem.UNSUPPORTED -> EcosystemCapability(
                        ecosystem = eco,
                        runtimeAvailable = false,
                        featureFlagEnabled = false,
                        managerAvailable = false,
                        discoveryCapable = false,
                        installCapable = false,
                        overallStatus = Compatibility.UNSUPPORTED,
                    )
                }
            }

    fun profileSummary(profile: InstallerProfile): String {
        val country = InstallerCatalogs.countryName(profile.countryCode)
        val langs = if (profile.preferredLanguages.isEmpty()) {
            "All languages"
        } else {
            profile.preferredLanguages.take(4).joinToString(", ") { it.uppercase() } +
                if (profile.preferredLanguages.size > 4) " +${profile.preferredLanguages.size - 4}" else ""
        }
        val ecos = if (profile.ecosystems.isEmpty()) {
            "All ecosystems"
        } else {
            "${profile.ecosystems.size} ecosystems"
        }
        return "$country · $langs · ${profile.adultContentPolicy.label} · $ecos"
    }

    /**
     * Performs preflight validation and builds the complete [InstallationManifest] for [profile].
     * Does not silently skip eligible repositories or extensions.
     */
    fun prepareOneTapManifest(
        profile: InstallerProfile,
        allRepos: List<SmartRepoItem>,
        capabilities: List<EcosystemCapability>,
        online: Boolean = true,
        urlValidator: (String) -> Boolean = { SourceUrlSecurity.validateRepoUrl(it) is SourceUrlSecurity.ValidationResult.Valid },
    ): InstallationManifest {
        val issues = mutableListOf<PreflightIssue>()
        if (!online) {
            issues += PreflightIssue(
                severity = PreflightSeverity.BLOCKER,
                code = "OFFLINE",
                message = "No internet connection. Connect and try again.",
            )
        }

        val capByEco = capabilities.associateBy { it.ecosystem }
        val supportedEcoSet = capabilities.filter { it.isReady }.map { it.ecosystem }.toSet()
        val targetEcosystems = if (profile.ecosystems.isEmpty()) {
            supportedEcoSet
        } else {
            profile.ecosystems.intersect(supportedEcoSet)
        }

        // Flag any requested ecosystem whose runtime/flag is unavailable.
        profile.ecosystems.forEach { eco ->
            val cap = capByEco[eco]
            if (cap == null || !cap.isReady) {
                issues += PreflightIssue(
                    severity = PreflightSeverity.WARNING,
                    code = "ECOSYSTEM_UNAVAILABLE",
                    message = cap?.note ?: "${eco.label} runtime is unavailable.",
                    ecosystem = eco,
                )
            }
        }

        val (summary, selectedUrls) = AutoSelectionEngine.autoSelectRepositories(
            repos = allRepos,
            selectedEcosystems = targetEcosystems,
            profile = profile,
            includeAlreadyAddedForScan = true,
        )

        val uniqueSelectedRepos = allRepos
            .distinctBy { SmartInstallerEngine.normalizeUrl(it.url) }
            .filter { SmartInstallerEngine.normalizeUrl(it.url) in selectedUrls }

        val repoOps = mutableListOf<ManifestRepoOp>()
        for (repo in uniqueSelectedRepos) {
            val cap = capByEco[repo.ecosystem]
            if (cap == null || !cap.isReady) {
                issues += PreflightIssue(
                    severity = PreflightSeverity.WARNING,
                    code = "REPO_MANAGER_UNAVAILABLE",
                    message = "Skipping ${repo.name}: ${cap?.note ?: "${repo.ecosystem.label} manager unavailable."}",
                    repoUrl = repo.url,
                    ecosystem = repo.ecosystem,
                )
                continue
            }
            if (!urlValidator(repo.url)) {
                issues += PreflightIssue(
                    severity = PreflightSeverity.WARNING,
                    code = "INVALID_REPO_URL",
                    message = "Repository URL failed validation: ${repo.name}",
                    repoUrl = repo.url,
                    ecosystem = repo.ecosystem,
                )
                continue
            }
            repoOps += ManifestRepoOp(
                repoUrl = repo.url,
                repoName = repo.name,
                ecosystem = repo.ecosystem,
                alreadyAdded = repo.isAdded,
                operationType = if (repo.isAdded) "SYNC_EXISTING" else "ADD_AND_SYNC",
                status = RepoInstallPhaseStatus.WAITING,
                progressFraction = 0f,
            )
        }

        // Surface unavailable/incompatible repos from evaluation as warnings in preflight diagnostics.
        summary.unavailable.forEach { eval ->
            issues += PreflightIssue(
                severity = PreflightSeverity.WARNING,
                code = "REPO_UNAVAILABLE",
                message = "${eval.repo.name}: ${eval.reason}",
                repoUrl = eval.repo.url,
                ecosystem = eval.repo.ecosystem,
            )
        }

        if (repoOps.isEmpty()) {
            issues += PreflightIssue(
                severity = PreflightSeverity.BLOCKER,
                code = "NO_ELIGIBLE_REPOS",
                message = "No eligible repositories matched profile \"${profile.name}\".",
            )
        }

        val hasBlocker = issues.any { it.severity == PreflightSeverity.BLOCKER }
        return InstallationManifest(
            runId = UUID.randomUUID().toString().take(12),
            profileId = profile.id,
            profileName = profile.name,
            profileSummary = profileSummary(profile),
            phase = if (hasBlocker) OneTapRunPhase.FAILED else OneTapRunPhase.PREFLIGHT,
            startedAt = System.currentTimeMillis(),
            preflightIssues = issues,
            repos = repoOps,
            selectedEcosystems = targetEcosystems.sortedBy { it.ordinal },
            verifiedComplete = false,
            summaryError = issues.firstOrNull { it.severity == PreflightSeverity.BLOCKER }?.message,
        )
    }

    /**
     * Runs the complete Profile-driven One-Tap installation:
     * Preflight -> Phase A (Install Repositories) -> Phase B (Discover, Filter, Install & Verify Extensions).
     */
    suspend fun runOneTapInstall(
        context: Context?,
        profile: InstallerProfile,
        allReposOverride: List<SmartRepoItem>? = null,
        capabilitiesOverride: List<EcosystemCapability>? = null,
        onlineOverride: Boolean? = null,
        urlValidator: ((String) -> Boolean)? = null,
        repoInstaller: (suspend (SmartRepoItem) -> Result<Unit>)? = null,
        extensionDiscoverer: (suspend (SmartRepoItem) -> Result<List<SmartExtensionItem>>)? = null,
        extensionInstaller: (suspend (SmartExtensionItem) -> Result<Unit>)? = null,
        extensionVerifier: (suspend (SmartExtensionItem) -> Boolean)? = null,
    ): InstallationManifest = withContext(Dispatchers.IO) {
        if (context != null && repoInstaller == null && !DeveloperMode.isEnabled(context)) {
            val locked = InstallationManifest(
                profileId = profile.id,
                profileName = profile.name,
                phase = OneTapRunPhase.FAILED,
                summaryError = "Developer Mode is locked.",
            )
            _manifest.value = locked
            return@withContext locked
        }
        if (!runMutex.tryLock()) {
            return@withContext _manifest.value
        }
        try {
            val allRepos = allReposOverride
                ?: SmartInstallerEngine.loadRepositories(requireNotNull(context), force = false)
            val capabilities = capabilitiesOverride
                ?: inspectEcosystemCapabilities(requireNotNull(context))
            val online = onlineOverride
                ?: (if (context != null && repoInstaller == null) Connectivity.isOnline(context) else true)

            val prepared = prepareOneTapManifest(
                profile = profile,
                allRepos = allRepos,
                capabilities = capabilities,
                online = online,
                urlValidator = urlValidator ?: { url ->
                    SourceUrlSecurity.validateRepoUrl(url) is SourceUrlSecurity.ValidationResult.Valid
                },
            )
            publishManifest(context, prepared)
            if (prepared.phase == OneTapRunPhase.FAILED) {
                return@withContext prepared
            }

            val repoByUrl = allRepos.associateBy { SmartInstallerEngine.normalizeUrl(it.url) }
            val result = executeManifestRepos(
                context = context,
                profile = profile,
                initialManifest = prepared.copy(phase = OneTapRunPhase.INSTALLING),
                repoByUrl = repoByUrl,
                onlyFailed = false,
                repoInstaller = repoInstaller,
                extensionDiscoverer = extensionDiscoverer,
                extensionInstaller = extensionInstaller,
                extensionVerifier = extensionVerifier,
            )
            result
        } finally {
            runMutex.unlock()
        }
    }

    /**
     * Retries only failed repositories and failed extensions from the current manifest,
     * preserving all previously completed installations.
     */
    suspend fun retryFailed(
        context: Context?,
        profile: InstallerProfile,
        allReposOverride: List<SmartRepoItem>? = null,
        repoInstaller: (suspend (SmartRepoItem) -> Result<Unit>)? = null,
        extensionDiscoverer: (suspend (SmartRepoItem) -> Result<List<SmartExtensionItem>>)? = null,
        extensionInstaller: (suspend (SmartExtensionItem) -> Result<Unit>)? = null,
        extensionVerifier: (suspend (SmartExtensionItem) -> Boolean)? = null,
    ): InstallationManifest = withContext(Dispatchers.IO) {
        if (context != null && repoInstaller == null && !DeveloperMode.isEnabled(context)) {
            return@withContext _manifest.value
        }
        if (!runMutex.tryLock()) {
            return@withContext _manifest.value
        }
        try {
            val current = _manifest.value
            if (current.repos.isEmpty()) return@withContext current
            val allRepos = allReposOverride
                ?: SmartInstallerEngine.loadRepositories(requireNotNull(context), force = false)
            val repoByUrl = allRepos.associateBy { SmartInstallerEngine.normalizeUrl(it.url) }
            executeManifestRepos(
                context = context,
                profile = profile,
                initialManifest = current.copy(
                    phase = OneTapRunPhase.INSTALLING,
                    finishedAt = 0L,
                    verifiedComplete = false,
                    summaryError = null,
                ),
                repoByUrl = repoByUrl,
                onlyFailed = true,
                repoInstaller = repoInstaller,
                extensionDiscoverer = extensionDiscoverer,
                extensionInstaller = extensionInstaller,
                extensionVerifier = extensionVerifier,
            )
        } finally {
            runMutex.unlock()
        }
    }

    private suspend fun executeManifestRepos(
        context: Context?,
        profile: InstallerProfile,
        initialManifest: InstallationManifest,
        repoByUrl: Map<String, SmartRepoItem>,
        onlyFailed: Boolean,
        repoInstaller: (suspend (SmartRepoItem) -> Result<Unit>)?,
        extensionDiscoverer: (suspend (SmartRepoItem) -> Result<List<SmartExtensionItem>>)?,
        extensionInstaller: (suspend (SmartExtensionItem) -> Result<Unit>)?,
        extensionVerifier: (suspend (SmartExtensionItem) -> Boolean)?,
    ): InstallationManifest {
        val workingRepos = initialManifest.repos.toMutableList()
        var current = initialManifest
        publishManifest(context, current)

        val approvedUnknown = emptySet<String>()
        val seenExtensionIdentities = HashSet<String>()

        // Pre-seed already installed identities when retrying so duplicates are never re-run.
        if (onlyFailed) {
            workingRepos.forEach { r ->
                r.extensions.filter { it.status == InstallItemStatus.INSTALLED }.forEach {
                    seenExtensionIdentities += it.identity
                }
            }
        }

        for (i in workingRepos.indices) {
            val repoOp = workingRepos[i]
            val hasFailedExtensions = repoOp.extensions.any { it.status == InstallItemStatus.FAILED }
            if (onlyFailed && repoOp.status == RepoInstallPhaseStatus.COMPLETED && !hasFailedExtensions) {
                continue
            }
            val repoItem = repoByUrl[SmartInstallerEngine.normalizeUrl(repoOp.repoUrl)]
                ?: SmartRepoItem(
                    url = repoOp.repoUrl,
                    name = repoOp.repoName,
                    ecosystem = repoOp.ecosystem,
                    developer = "",
                    description = "",
                    extensionCount = null,
                    isAdded = repoOp.alreadyAdded,
                )

            fun updateRepo(updated: ManifestRepoOp) {
                workingRepos[i] = updated
                current = current.copy(repos = workingRepos.toList())
                publishManifest(context, current)
            }

            try {
                // Phase A: Repository Installation (skip if already added or already completed)
                var repoAddedOk = repoOp.alreadyAdded || (onlyFailed && repoOp.extensions.isNotEmpty())
                if (!repoAddedOk) {
                    updateRepo(
                        repoOp.copy(
                            status = RepoInstallPhaseStatus.INSTALLING_REPO,
                            progressFraction = 0.2f,
                            error = null,
                        ),
                    )
                    val repoRes = retryTransient {
                        if (repoInstaller != null) {
                            repoInstaller(repoItem)
                        } else {
                            MySourcesStore.addSource(requireNotNull(context), repoItem.url, repoItem.directoryRepo).map { }
                        }
                    }
                    if (repoRes.isFailure) {
                        val errMsg = repoRes.exceptionOrNull()?.let { OnlineErrors.friendly(it) }
                            ?: "Repository installation failed"
                        updateRepo(
                            repoOp.copy(
                                status = RepoInstallPhaseStatus.FAILED,
                                progressFraction = 0f,
                                retryCount = repoOp.retryCount + 1,
                                error = errMsg,
                            ),
                        )
                        continue
                    }
                    repoAddedOk = true
                }

                // Phase B.1: Discover extensions from confirmed repository
                updateRepo(
                    workingRepos[i].copy(
                        alreadyAdded = repoAddedOk,
                        status = RepoInstallPhaseStatus.DISCOVERING_EXTENSIONS,
                        progressFraction = 0.4f,
                        error = null,
                    ),
                )
                val discoveryRes = retryTransient {
                    if (extensionDiscoverer != null) {
                        extensionDiscoverer(repoItem)
                    } else {
                        SmartInstallerEngine.loadExtensionsForRepo(requireNotNull(context), repoItem, force = true)
                    }
                }
                if (discoveryRes.isFailure) {
                    val errMsg = discoveryRes.exceptionOrNull()?.let { OnlineErrors.friendly(it) }
                        ?: "Extension discovery failed"
                    updateRepo(
                        workingRepos[i].copy(
                            status = RepoInstallPhaseStatus.FAILED,
                            progressFraction = 0.4f,
                            retryCount = workingRepos[i].retryCount + 1,
                            error = errMsg,
                        ),
                    )
                    continue
                }

                val discovered = discoveryRes.getOrDefault(emptyList()).distinctBy { it.identity }
                val autoSelect = AutoSelectionEngine.autoSelectExtensions(
                    extensions = discovered,
                    profile = profile,
                    selectedEcosystems = current.selectedEcosystems.toSet(),
                    languageFilters = profile.preferredLanguages.toSet(),
                    categoryFilters = profile.categories,
                    approvedRepoUrls = setOf(SmartInstallerEngine.normalizeUrl(repoItem.url)),
                )
                val strictMode = NsfwStrictPolicyEngine.isNsfwStrictModeEnabled(context, profile)
                val selectedItems = discovered.filter { it.identity in autoSelect.finalSelectedIdentities }
                val review = SmartInstallerEngine.buildReviewSummary(
                    selectedItems = selectedItems,
                    approvedUnknownIdentities = if (strictMode) emptySet() else approvedUnknown,
                    policy = profile.safetyPolicy,
                    includeLimitedCompatibility = profile.includeLimitedCompatibility,
                    nsfwStrictMode = strictMode,
                    resolveDependency = { depId -> discovered.firstOrNull { it.rawId == depId || it.identity == depId } },
                )

                val existingFailedIds = if (onlyFailed) {
                    repoOp.extensions.filter { it.status == InstallItemStatus.FAILED }.map { it.identity }.toSet()
                } else emptySet()

                val extOps = mutableListOf<ManifestExtensionOp>()
                // Record skipped/already-installed/incompatible items transparently
                discovered.filter { it.installed && !it.updateAvailable }.forEach {
                    extOps += it.toManifestOp(InstallItemStatus.SKIPPED, "Already installed", verified = true)
                }
                review.incompatible.forEach {
                    extOps += it.toManifestOp(InstallItemStatus.INCOMPATIBLE, it.compatibilityReason ?: "Incompatible")
                }

                val toInstall = review.approvedToInstall.filter { item ->
                    if (!seenExtensionIdentities.add(item.identity)) {
                        false
                    } else if (onlyFailed && existingFailedIds.isNotEmpty()) {
                        item.identity in existingFailedIds
                    } else {
                        true
                    }
                }
                val extStartIdx = extOps.size
                toInstall.forEach { extOps += it.toManifestOp(InstallItemStatus.PENDING, null) }

                updateRepo(
                    workingRepos[i].copy(
                        status = if (toInstall.isEmpty()) RepoInstallPhaseStatus.COMPLETED else RepoInstallPhaseStatus.INSTALLING_EXTENSIONS,
                        progressFraction = if (toInstall.isEmpty()) 1f else 0.5f,
                        discoveredCount = discovered.size,
                        eligibleCount = toInstall.size,
                        installedExtensionCount = extOps.count { it.status == InstallItemStatus.INSTALLED },
                        skippedExtensionCount = extOps.count { it.status == InstallItemStatus.SKIPPED || it.status == InstallItemStatus.INCOMPATIBLE },
                        extensions = extOps.toList(),
                    ),
                )

                // Phase B.2: Install eligible extensions and verify each one
                for (offset in toInstall.indices) {
                    val idx = extStartIdx + offset
                    val item = toInstall[offset]
                    extOps[idx] = extOps[idx].copy(status = InstallItemStatus.INSTALLING, message = "Installing...")
                    updateRepo(
                        workingRepos[i].copy(
                            status = RepoInstallPhaseStatus.INSTALLING_EXTENSIONS,
                            progressFraction = 0.5f + 0.5f * (offset.toFloat() / toInstall.size.coerceAtLeast(1)),
                            extensions = extOps.toList(),
                        ),
                    )

                    val installRes = retryTransient {
                        if (extensionInstaller != null) {
                            extensionInstaller(item)
                        } else {
                            SmartInstallerEngine.routeInstallToManager(requireNotNull(context), item)
                        }
                    }

                    val verified = if (installRes.isSuccess) {
                        if (extensionVerifier != null) {
                            extensionVerifier(item)
                        } else {
                            verifyExtensionInstalled(requireNotNull(context), item)
                        }
                    } else {
                        false
                    }

                    extOps[idx] = if (installRes.isSuccess && verified) {
                        extOps[idx].copy(
                            status = InstallItemStatus.INSTALLED,
                            message = "Installed & verified",
                            verifiedInstalled = true,
                        )
                    } else {
                        val reason = installRes.exceptionOrNull()?.let { OnlineErrors.friendly(it) }
                            ?: if (installRes.isSuccess) "Manager did not confirm installation" else "Installation failed"
                        extOps[idx] = extOps[idx].copy(
                            status = InstallItemStatus.FAILED,
                            retryCount = extOps[idx].retryCount + 1,
                            message = reason,
                            verifiedInstalled = false,
                        )
                        extOps[idx]
                    }

                    val doneCount = offset + 1
                    updateRepo(
                        workingRepos[i].copy(
                            progressFraction = 0.5f + 0.5f * (doneCount.toFloat() / toInstall.size.coerceAtLeast(1)),
                            installedExtensionCount = extOps.count { it.status == InstallItemStatus.INSTALLED },
                            failedExtensionCount = extOps.count { it.status == InstallItemStatus.FAILED },
                            skippedExtensionCount = extOps.count { it.status == InstallItemStatus.SKIPPED || it.status == InstallItemStatus.INCOMPATIBLE },
                            extensions = extOps.toList(),
                        ),
                    )
                }

                val failedExtCount = extOps.count { it.status == InstallItemStatus.FAILED }
                val finalRepoStatus = if (failedExtCount == 0) RepoInstallPhaseStatus.COMPLETED else RepoInstallPhaseStatus.FAILED
                val finalRepoErr = if (failedExtCount > 0) "$failedExtCount extension(s) failed to install" else null
                updateRepo(
                    workingRepos[i].copy(
                        status = finalRepoStatus,
                        progressFraction = if (finalRepoStatus == RepoInstallPhaseStatus.COMPLETED) 1f else 0.85f,
                        installedExtensionCount = extOps.count { it.status == InstallItemStatus.INSTALLED },
                        failedExtensionCount = failedExtCount,
                        skippedExtensionCount = extOps.count { it.status == InstallItemStatus.SKIPPED || it.status == InstallItemStatus.INCOMPATIBLE },
                        error = finalRepoErr,
                        extensions = extOps.toList(),
                    ),
                )
            } catch (c: CancellationException) {
                current = current.copy(
                    phase = OneTapRunPhase.CANCELLED,
                    finishedAt = System.currentTimeMillis(),
                    repos = workingRepos.toList(),
                    verifiedComplete = false,
                    summaryError = "Installation cancelled by user.",
                )
                publishManifest(context, current)
                recordHistory(context, profile, current, cancelled = true)
                throw c
            } catch (t: Throwable) {
                updateRepo(
                    workingRepos[i].copy(
                        status = RepoInstallPhaseStatus.FAILED,
                        error = OnlineErrors.friendly(t),
                    ),
                )
            }
        }

        if (context != null && repoInstaller == null) {
            runCatching { OnlineRepository.clearCaches() }
            runCatching { MySourcesStore.reconcileFromManagers(context.applicationContext) }
        }

        val failedRepos = workingRepos.count { it.status == RepoInstallPhaseStatus.FAILED }
        val failedExts = workingRepos.sumOf { it.failedExtensionCount }
        val allVerified = failedRepos == 0 && failedExts == 0 && workingRepos.isNotEmpty()
        val finalPhase = if (allVerified) OneTapRunPhase.COMPLETED else OneTapRunPhase.COMPLETED_WITH_ISSUES
        val finalManifest = current.copy(
            phase = finalPhase,
            finishedAt = System.currentTimeMillis(),
            repos = workingRepos.toList(),
            verifiedComplete = allVerified,
            summaryError = if (allVerified) null else "Some repositories or extensions could not be completed.",
        )
        publishManifest(context, finalManifest)
        recordHistory(context, profile, finalManifest, cancelled = false)
        return finalManifest
    }

    private suspend fun <T> retryTransient(block: suspend () -> Result<T>): Result<T> {
        var attempt = 0
        while (true) {
            val res = try {
                block()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Result.failure(t)
            }
            if (res.isSuccess) return res
            val err = res.exceptionOrNull()
            val transient = err is SocketTimeoutException || err is IOException
            if (!transient || attempt >= MAX_TRANSIENT_RETRIES) return res
            attempt++
            delay(350L * attempt)
        }
    }

    internal fun verifyExtensionInstalled(context: Context, item: SmartExtensionItem): Boolean =
        when (item.ecosystem) {
            SourceEcosystem.CLOUDSTREAM -> {
                val installed = ExtensionManager.state.value.installed.firstOrNull {
                    it.internalName == item.rawId &&
                        SmartInstallerEngine.normalizeUrl(it.repoUrl) == SmartInstallerEngine.normalizeUrl(item.repoUrl)
                }
                installed != null && DeveloperSetupManager.isCorrectlyInstalled(context, installed)
            }
            SourceEcosystem.VEGA,
            SourceEcosystem.NUVIO,
            SourceEcosystem.SKYSTREAM,
            SourceEcosystem.HIKARI,
            SourceEcosystem.ZANGETSU,
            -> {
                val hub = toHubEcosystem(item.ecosystem)
                EcosystemRegistry.state.value.installed.any {
                    it.id == item.rawId && it.ecosystem == hub &&
                        SmartInstallerEngine.normalizeUrl(it.repoUrl) == SmartInstallerEngine.normalizeUrl(item.repoUrl)
                }
            }
            SourceEcosystem.MANGAYOMI ->
                JsSources.state.value.installed.any { it.id == item.rawId }
            SourceEcosystem.ANIYOMI, SourceEcosystem.MIHON ->
                TachiyomiExtensions.state.value.installed.any { it.pkg == item.rawId }
            SourceEcosystem.STREMIO ->
                StremioAddons.addons.value.any {
                    SmartInstallerEngine.normalizeUrl(it.manifestUrl) == SmartInstallerEngine.normalizeUrl(item.repoUrl)
                }
            SourceEcosystem.UNSUPPORTED -> false
        }

    fun clearManifest() {
        _manifest.value = InstallationManifest()
    }

    private fun SmartExtensionItem.toManifestOp(
        status: InstallItemStatus,
        message: String?,
        verified: Boolean = false,
    ) = ManifestExtensionOp(
        identity = identity,
        rawId = rawId,
        name = name,
        ecosystem = ecosystem,
        repoUrl = repoUrl,
        repoName = repoName,
        version = version,
        status = status,
        safetyClassification = safety.classification,
        dependencies = dependencies,
        message = message,
        verifiedInstalled = verified,
    )

    private fun toHubEcosystem(eco: SourceEcosystem): SourceHub.Ecosystem? = when (eco) {
        SourceEcosystem.VEGA -> SourceHub.Ecosystem.VEGA
        SourceEcosystem.NUVIO -> SourceHub.Ecosystem.NUVIO
        SourceEcosystem.SKYSTREAM -> SourceHub.Ecosystem.SKYSTREAM
        SourceEcosystem.HIKARI -> SourceHub.Ecosystem.HIKARI
        SourceEcosystem.ZANGETSU -> SourceHub.Ecosystem.ZANGETSU
        else -> null
    }

    private fun manifestFile(context: Context, profileId: String): File {
        val base = if (profileId == Profiles.DEFAULT) {
            context.applicationContext.filesDir
        } else {
            File(context.applicationContext.filesDir, "profiles/$profileId").apply { mkdirs() }
        }
        return File(base, "one_tap_manifest.json")
    }

    private fun publishManifest(context: Context?, manifest: InstallationManifest) {
        _manifest.value = manifest
        if (context != null && manifest.runId.isNotBlank()) {
            runCatching {
                val pid = Profiles.currentId(context)
                SafeJsonFile.write(manifestFile(context, pid), encodeManifest(manifest))
            }
        }
    }

    fun loadSavedManifest(context: Context, profileId: String = Profiles.currentId(context)): InstallationManifest? {
        val loaded = SafeJsonFile.read(manifestFile(context, profileId)) { decodeManifest(it) }.value ?: return null
        val normalized = if (loaded.isRunning) {
            loaded.copy(
                phase = OneTapRunPhase.COMPLETED_WITH_ISSUES,
                summaryError = "Previous installation was interrupted. Tap Retry to resume.",
                repos = loaded.repos.map { r ->
                    if (r.status != RepoInstallPhaseStatus.COMPLETED && r.status != RepoInstallPhaseStatus.FAILED) {
                        r.copy(status = RepoInstallPhaseStatus.FAILED, error = "Interrupted before completion")
                    } else r
                },
            )
        } else loaded
        _manifest.value = normalized
        return normalized
    }

    private fun recordHistory(
        context: Context?,
        profile: InstallerProfile,
        manifest: InstallationManifest,
        cancelled: Boolean,
    ) {
        if (context == null) return
        runCatching {
            val pid = Profiles.currentId(context)
            SmartInstallerProfilesStore.recordHistory(
                context = context,
                entry = InstallHistoryEntry(
                    id = manifest.runId.ifBlank { UUID.randomUUID().toString().take(12) },
                    profileId = pid,
                    installerProfileId = profile.id,
                    timestamp = manifest.finishedAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    total = manifest.totalExtensions,
                    installedCount = manifest.installedExtensions,
                    skippedCount = manifest.skippedExtensions,
                    incompatibleCount = 0,
                    failedCount = manifest.failedExtensions,
                    cancelled = cancelled,
                    ecosystems = manifest.selectedEcosystems,
                    failedNames = manifest.repos.filter { it.status == RepoInstallPhaseStatus.FAILED }.map { it.repoName },
                ),
                appProfileId = pid,
            )
        }
    }

    internal fun encodeManifest(m: InstallationManifest): String = JSONObject().apply {
        put("runId", m.runId)
        put("profileId", m.profileId)
        put("profileName", m.profileName)
        put("profileSummary", m.profileSummary)
        put("phase", m.phase.name)
        put("startedAt", m.startedAt)
        put("finishedAt", m.finishedAt)
        put("verifiedComplete", m.verifiedComplete)
        put("summaryError", m.summaryError ?: "")
        put("selectedEcosystems", JSONArray(m.selectedEcosystems.map { it.name }))
        put(
            "repos",
            JSONArray().apply {
                m.repos.forEach { r ->
                    put(
                        JSONObject().apply {
                            put("repoUrl", r.repoUrl)
                            put("repoName", r.repoName)
                            put("ecosystem", r.ecosystem.name)
                            put("alreadyAdded", r.alreadyAdded)
                            put("operationType", r.operationType)
                            put("status", r.status.name)
                            put("progressFraction", r.progressFraction.toDouble())
                            put("discoveredCount", r.discoveredCount)
                            put("eligibleCount", r.eligibleCount)
                            put("installedExtensionCount", r.installedExtensionCount)
                            put("failedExtensionCount", r.failedExtensionCount)
                            put("skippedExtensionCount", r.skippedExtensionCount)
                            put("error", r.error ?: "")
                        },
                    )
                }
            },
        )
    }.toString()

    internal fun decodeManifest(text: String): InstallationManifest {
        val o = JSONObject(text)
        val ecos = o.optJSONArray("selectedEcosystems")?.let { arr ->
            (0 until arr.length()).mapNotNull { runCatching { SourceEcosystem.valueOf(arr.getString(it)) }.getOrNull() }
        }.orEmpty()
        val reposArr = o.optJSONArray("repos") ?: JSONArray()
        val repos = (0 until reposArr.length()).mapNotNull { i ->
            val r = reposArr.optJSONObject(i) ?: return@mapNotNull null
            val eco = runCatching { SourceEcosystem.valueOf(r.optString("ecosystem")) }.getOrDefault(SourceEcosystem.CLOUDSTREAM)
            val status = runCatching { RepoInstallPhaseStatus.valueOf(r.optString("status")) }.getOrDefault(RepoInstallPhaseStatus.WAITING)
            ManifestRepoOp(
                repoUrl = r.optString("repoUrl"),
                repoName = r.optString("repoName"),
                ecosystem = eco,
                alreadyAdded = r.optBoolean("alreadyAdded", false),
                operationType = r.optString("operationType", "ADD_AND_SYNC"),
                status = status,
                progressFraction = r.optDouble("progressFraction", 0.0).toFloat(),
                discoveredCount = r.optInt("discoveredCount", 0),
                eligibleCount = r.optInt("eligibleCount", 0),
                installedExtensionCount = r.optInt("installedExtensionCount", 0),
                failedExtensionCount = r.optInt("failedExtensionCount", 0),
                skippedExtensionCount = r.optInt("skippedExtensionCount", 0),
                error = r.optString("error").ifBlank { null },
            )
        }
        return InstallationManifest(
            runId = o.optString("runId"),
            profileId = o.optString("profileId"),
            profileName = o.optString("profileName"),
            profileSummary = o.optString("profileSummary"),
            phase = runCatching { OneTapRunPhase.valueOf(o.optString("phase")) }.getOrDefault(OneTapRunPhase.IDLE),
            startedAt = o.optLong("startedAt", 0L),
            finishedAt = o.optLong("finishedAt", 0L),
            repos = repos,
            selectedEcosystems = ecos,
            verifiedComplete = o.optBoolean("verifiedComplete", false),
            summaryError = o.optString("summaryError").ifBlank { null },
        )
    }
}
