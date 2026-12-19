/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer.installer

import android.content.Context
import com.shintopc.cinova.online.AdultContent
import com.shintopc.cinova.sources.directory.Compatibility
import com.shintopc.cinova.sources.directory.SourceEcosystem
import com.shintopc.cinova.sources.directory.SyncStatus
import com.shintopc.cinova.sources.directory.TrustClassification
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Smart Installer 2.0 Automatic Repository & Extension Selection Engine.
 *
 * Evaluates repositories against the active [InstallerProfile] and filters, discovers extensions
 * concurrently with bounded parallelism and per-repository error isolation, and automatically
 * selects only eligible SAFE extensions while preserving manual controls.
 */
object AutoSelectionEngine {

    private val discoveryCache = ConcurrentHashMap<String, List<SmartExtensionItem>>()
    private val discoveryMutex = Mutex()

    private val _discoveryState = MutableStateFlow(DiscoveryProgressState())
    val discoveryState: StateFlow<DiscoveryProgressState> = _discoveryState.asStateFlow()

    // region Repository Evaluation & Auto-Selection

    fun getRepositoryEligibility(
        repo: SmartRepoItem,
        selectedEcosystems: Set<SourceEcosystem>,
        profile: InstallerProfile,
        languageFilters: Set<String> = emptySet(),
        trustFilter: TrustClassification? = null,
    ): RepoEvaluation {
        val effectiveEcosystems = selectedEcosystems.ifEmpty { profile.ecosystems }
        val indianRegional = SafetyClassifier.isIndianRegional(
            langCode = repo.languages.firstOrNull(),
            tags = repo.regionalTags,
            name = repo.name,
            description = repo.description,
        )
        val effectiveLangs = languageFilters.ifEmpty { profile.preferredLanguages.toSet() }
            .map { SafetyClassifier.normalizeLanguage(it) }
            .filter { it.isNotBlank() }
            .toSet()
        val repoLangs = repo.languages.map { SafetyClassifier.normalizeLanguage(it) }.filter { it.isNotBlank() }.toSet()
        val customRegionMatch = profile.regionalPriority == RegionalPriority.CUSTOM && (
            profile.customPriorityCountries.any { c ->
                c.equals(profile.countryCode, ignoreCase = true) ||
                    repo.regionalTags.any { it.contains(c, ignoreCase = true) } ||
                    repo.name.contains(c, ignoreCase = true)
            } || profile.customPriorityRegions.any { reg ->
                repo.regionalTags.any { it.contains(reg, ignoreCase = true) } ||
                    repo.description.contains(reg, ignoreCase = true)
            }
            )
        val langMatch = effectiveLangs.isEmpty() ||
            repoLangs.isEmpty() ||
            "multi" in repoLangs ||
            repoLangs.any { it in effectiveLangs } ||
            (profile.effectivePrioritizeIndianRegional && indianRegional) ||
            customRegionMatch

        if (effectiveEcosystems.isNotEmpty() && repo.ecosystem !in effectiveEcosystems) {
            return RepoEvaluation(repo, RepoEligibilityCategory.EXCLUDED, "Ecosystem ${repo.ecosystem.label} not selected", indianRegional, langMatch)
        }

        val compatOk = when (repo.compatibility) {
            Compatibility.SUPPORTED -> true
            Compatibility.LIMITED -> profile.includeLimitedCompatibility
            Compatibility.UNSUPPORTED -> false
        }
        if (!compatOk) {
            return RepoEvaluation(
                repo,
                RepoEligibilityCategory.INCOMPATIBLE,
                repo.compatibilityNote ?: "Incompatible (${repo.compatibility.label})",
                indianRegional,
                langMatch,
            )
        }

        if (repo.syncStatus == SyncStatus.ERROR || repo.trust == TrustClassification.UNAVAILABLE) {
            return RepoEvaluation(
                repo,
                RepoEligibilityCategory.UNAVAILABLE,
                repo.syncError ?: "Repository is currently unavailable",
                indianRegional,
                langMatch,
            )
        }

        val strictMode = NsfwStrictPolicyEngine.isNsfwStrictModeEnabled(profile = profile)
        if (strictMode) {
            val strictRepoCheck = NsfwStrictPolicyEngine.classifyRepository(repo, strictMode = true)
            if (!strictRepoCheck.allowed) {
                return RepoEvaluation(
                    repo,
                    RepoEligibilityCategory.EXCLUDED,
                    strictRepoCheck.reason,
                    indianRegional,
                    langMatch,
                )
            }
        }

        val isAdultRepo = repo.adultOnly || AdultContent.isNsfwRepo(repo.url, repo.name, repo.description, repo.adultOnly)
        val adultOnlyCategories = InstallerCatalogs.isAdultOnlyCategorySelection(profile.categories)
        val policyAllowsAdultRepo = when (profile.adultContentPolicy.safetyPolicy) {
            SafetyPolicy.ALLOW_ALL_WITH_REVIEW -> true
            SafetyPolicy.ALLOW_18_PLUS -> InstallerCatalogs.allows18PlusCategory(profile.categories)
            SafetyPolicy.STRICT_SAFE -> false
        }
        if (isAdultRepo && !policyAllowsAdultRepo) {
            return RepoEvaluation(
                repo,
                RepoEligibilityCategory.EXCLUDED,
                "Adult-only repository excluded by ${profile.name} safety policy",
                indianRegional,
                langMatch,
            )
        }
        if (adultOnlyCategories && !isAdultRepo) {
            return RepoEvaluation(
                repo,
                RepoEligibilityCategory.EXCLUDED,
                "Non-adult repository excluded by ${profile.name} 18+ / NSFW category filter",
                indianRegional,
                langMatch,
            )
        }

        if (trustFilter != null && repo.trust != trustFilter) {
            return RepoEvaluation(
                repo,
                RepoEligibilityCategory.EXCLUDED,
                "Does not match trust filter (${trustFilter.label})",
                indianRegional,
                langMatch,
            )
        }

        if (repo.isAdded) {
            return RepoEvaluation(
                repo,
                RepoEligibilityCategory.ALREADY_ADDED,
                "Already added to this profile",
                indianRegional,
                langMatch,
            )
        }

        if (repo.trust == TrustClassification.UNVERIFIED) {
            return if (profile.includeUnverifiedReposInReview) {
                RepoEvaluation(
                    repo,
                    RepoEligibilityCategory.REQUIRES_REVIEW,
                    "Unverified repository; manual review required",
                    indianRegional,
                    langMatch,
                )
            } else {
                RepoEvaluation(
                    repo,
                    RepoEligibilityCategory.EXCLUDED,
                    "Unverified repository excluded by profile",
                    indianRegional,
                    langMatch,
                )
            }
        }

        if (repo.languages.isEmpty() && repo.description.isBlank() && repo.trust != TrustClassification.OFFICIAL) {
            return RepoEvaluation(
                repo,
                RepoEligibilityCategory.REQUIRES_REVIEW,
                "Incomplete repository metadata; manual review required",
                indianRegional,
                langMatch,
            )
        }

        if (effectiveLangs.isNotEmpty() && repoLangs.isNotEmpty() && !langMatch) {
            return RepoEvaluation(
                repo,
                RepoEligibilityCategory.EXCLUDED,
                "Repository languages (${repoLangs.joinToString(", ") { it.uppercase() }}) do not match filter",
                indianRegional,
                languageMatch = false,
            )
        }

        val reason = buildString {
            append("Eligible (${repo.trust.label}")
            if (indianRegional) append(" · Indian Regional")
            if (repoLangs.isNotEmpty()) append(" · ${repoLangs.joinToString(", ") { it.uppercase() }}")
            append(")")
        }
        return RepoEvaluation(
            repo,
            RepoEligibilityCategory.AUTO_SELECTED,
            reason,
            indianRegional,
            langMatch,
        )
    }

    fun evaluateRepositories(
        repos: List<SmartRepoItem>,
        selectedEcosystems: Set<SourceEcosystem>,
        profile: InstallerProfile,
        languageFilters: Set<String> = emptySet(),
        trustFilter: TrustClassification? = null,
    ): List<RepoEvaluation> {
        val evaluated = repos.distinctBy { SmartInstallerEngine.normalizeUrl(it.url) }.map { repo ->
            getRepositoryEligibility(repo, selectedEcosystems, profile, languageFilters, trustFilter)
        }
        return evaluated.sortedWith(
            compareBy<RepoEvaluation> { it.category.ordinal }
                .thenByDescending { profile.prioritizeIndianRegional && it.indianRegionalPriority }
                .thenByDescending { it.languageMatch }
                .thenBy { it.repo.ecosystem.ordinal }
                .thenBy { it.repo.name.lowercase() },
        )
    }

    fun buildRepositorySelectionSummary(evaluations: List<RepoEvaluation>): RepoSelectionSummary =
        RepoSelectionSummary(
            evaluations = evaluations,
            autoSelected = evaluations.filter { it.category == RepoEligibilityCategory.AUTO_SELECTED },
            requiresReview = evaluations.filter { it.category == RepoEligibilityCategory.REQUIRES_REVIEW },
            excluded = evaluations.filter { it.category == RepoEligibilityCategory.EXCLUDED },
            alreadyAdded = evaluations.filter { it.category == RepoEligibilityCategory.ALREADY_ADDED },
            incompatible = evaluations.filter { it.category == RepoEligibilityCategory.INCOMPATIBLE },
            unavailable = evaluations.filter { it.category == RepoEligibilityCategory.UNAVAILABLE },
        )

    fun autoSelectRepositories(
        repos: List<SmartRepoItem>,
        selectedEcosystems: Set<SourceEcosystem>,
        profile: InstallerProfile,
        languageFilters: Set<String> = emptySet(),
        trustFilter: TrustClassification? = null,
        includeAlreadyAddedForScan: Boolean = true,
    ): Pair<RepoSelectionSummary, Set<String>> {
        val evals = evaluateRepositories(repos, selectedEcosystems, profile, languageFilters, trustFilter)
        val summary = buildRepositorySelectionSummary(evals)
        val selectedUrls = buildSet {
            summary.autoSelected.forEach { add(SmartInstallerEngine.normalizeUrl(it.repo.url)) }
            if (includeAlreadyAddedForScan) {
                summary.alreadyAdded.forEach { add(SmartInstallerEngine.normalizeUrl(it.repo.url)) }
            }
        }
        return summary to selectedUrls
    }

    // endregion

    // region Automatic Extension Discovery

    suspend fun discoverExtensions(
        context: Context?,
        reposToScan: List<SmartRepoItem>,
        existingResults: Map<String, List<SmartExtensionItem>> = emptyMap(),
        force: Boolean = false,
        maxConcurrency: Int = 4,
        loader: (suspend (SmartRepoItem) -> Result<List<SmartExtensionItem>>)? = null,
    ): Map<String, List<SmartExtensionItem>> = withContext(Dispatchers.IO) {
        val uniqueRepos = reposToScan.distinctBy { SmartInstallerEngine.normalizeUrl(it.url) }
        val results = ConcurrentHashMap<String, List<SmartExtensionItem>>().apply {
            putAll(existingResults)
        }
        val failures = ConcurrentHashMap<String, DiscoveryRepoFailure>()
        val progressLock = Any()
        var completed = 0
        val total = uniqueRepos.size

        discoveryMutex.withLock {
            _discoveryState.value = DiscoveryProgressState(
                inProgress = total > 0,
                cancelled = false,
                totalRepos = total,
                completedRepos = 0,
                currentRepoName = null,
                discoveredCount = results.values.sumOf { it.size },
                failures = emptyList(),
            )

            val semaphore = Semaphore(maxConcurrency.coerceAtLeast(1))
            try {
                coroutineScope {
                    uniqueRepos.map { repo ->
                        async {
                            val key = SmartInstallerEngine.normalizeUrl(repo.url)
                            semaphore.withPermit {
                                synchronized(progressLock) {
                                    _discoveryState.value = _discoveryState.value.copy(
                                        currentRepoName = repo.name,
                                    )
                                }
                                val cached = if (!force) discoveryCache[key] else null
                                val outcome = if (cached != null) {
                                    Result.success(cached)
                                } else {
                                    try {
                                        if (loader != null) {
                                            loader(repo)
                                        } else {
                                            SmartInstallerEngine.loadExtensionsForRepo(
                                                requireNotNull(context) { "Context required for network discovery" },
                                                repo,
                                                force = force,
                                            )
                                        }
                                    } catch (c: CancellationException) {
                                        throw c
                                    } catch (t: Throwable) {
                                        Result.failure(t)
                                    }
                                }

                                outcome.fold(
                                    onSuccess = { items ->
                                        discoveryCache[key] = items
                                        results[key] = items
                                        failures.remove(key)
                                    },
                                    onFailure = { err ->
                                        failures[key] = DiscoveryRepoFailure(
                                            repoUrl = repo.url,
                                            repoName = repo.name,
                                            ecosystem = repo.ecosystem,
                                            error = err.message ?: "Discovery failed",
                                        )
                                    },
                                )

                                synchronized(progressLock) {
                                    completed++
                                    _discoveryState.value = DiscoveryProgressState(
                                        inProgress = completed < total,
                                        cancelled = false,
                                        totalRepos = total,
                                        completedRepos = completed,
                                        currentRepoName = if (completed < total) repo.name else null,
                                        discoveredCount = results.values.sumOf { it.size },
                                        failures = failures.values.toList(),
                                    )
                                }
                            }
                        }
                    }.awaitAll()
                }
            } catch (c: CancellationException) {
                _discoveryState.value = _discoveryState.value.copy(
                    inProgress = false,
                    cancelled = true,
                    currentRepoName = null,
                    discoveredCount = results.values.sumOf { it.size },
                    failures = failures.values.toList(),
                )
                throw c
            }

            _discoveryState.value = DiscoveryProgressState(
                inProgress = false,
                cancelled = false,
                totalRepos = total,
                completedRepos = completed,
                currentRepoName = null,
                discoveredCount = results.values.sumOf { it.size },
                failures = failures.values.toList(),
            )
            results.toMap()
        }
    }

    suspend fun retryFailedDiscovery(
        context: Context?,
        allRepos: List<SmartRepoItem>,
        existingResults: Map<String, List<SmartExtensionItem>>,
        maxConcurrency: Int = 4,
        loader: (suspend (SmartRepoItem) -> Result<List<SmartExtensionItem>>)? = null,
    ): Map<String, List<SmartExtensionItem>> {
        val failedUrls = _discoveryState.value.failures.map { SmartInstallerEngine.normalizeUrl(it.repoUrl) }.toSet()
        if (failedUrls.isEmpty()) return existingResults
        val toRetry = allRepos.filter { SmartInstallerEngine.normalizeUrl(it.url) in failedUrls }
        return discoverExtensions(
            context = context,
            reposToScan = toRetry,
            existingResults = existingResults,
            force = true,
            maxConcurrency = maxConcurrency,
            loader = loader,
        )
    }

    fun clearDiscoveryCache() {
        discoveryCache.clear()
        _discoveryState.value = DiscoveryProgressState()
    }

    // endregion

    // region Automatic Extension Selection

    /**
     * Evaluates discovered extensions against [profile] and user filters.
     *
     * Rules:
     * - Never auto-selects UNKNOWN, 18_PLUS, NSFW, or UNSUPPORTED extensions.
     * - Never auto-selects extensions from UNVERIFIED repositories unless explicitly approved.
     * - Preserves deliberate [manualSelectedIdentities] and [manualDeselectedIdentities].
     */
    fun autoSelectExtensions(
        extensions: List<SmartExtensionItem>,
        profile: InstallerProfile,
        selectedEcosystems: Set<SourceEcosystem> = emptySet(),
        languageFilters: Set<String> = emptySet(),
        categoryFilters: Set<String> = emptySet(),
        approvedRepoUrls: Set<String> = emptySet(),
        manualSelectedIdentities: Set<String> = emptySet(),
        manualDeselectedIdentities: Set<String> = emptySet(),
    ): ExtensionAutoSelectResult {
        val unique = extensions.distinctBy { it.identity }
        val effectiveEcosystems = selectedEcosystems.ifEmpty { profile.ecosystems }
        val effectiveLanguages = languageFilters.ifEmpty { profile.preferredLanguages.toSet() }
            .map { SafetyClassifier.normalizeLanguage(it) }
            .filter { it.isNotBlank() }
            .toSet()
        val effectiveCategories = categoryFilters.ifEmpty { profile.categories }

        val autoSelected = LinkedHashSet<String>()
        val requiresReview = LinkedHashSet<String>()
        val excluded = LinkedHashSet<String>()
        var alreadyInstalledCount = 0
        var updatesAvailableCount = 0

        val strictMode = NsfwStrictPolicyEngine.isNsfwStrictModeEnabled(profile = profile)
        val extensionsById = unique.associateBy { it.rawId }

        for (item in unique) {
            if (item.installed && !item.updateAvailable) {
                alreadyInstalledCount++
                continue
            }
            if (item.installed && item.updateAvailable) {
                updatesAvailableCount++
            }

            if (effectiveEcosystems.isNotEmpty() && item.ecosystem !in effectiveEcosystems) {
                excluded += item.identity
                continue
            }

            val compatOk = when (item.compatibility) {
                Compatibility.SUPPORTED -> true
                Compatibility.LIMITED -> profile.includeLimitedCompatibility
                Compatibility.UNSUPPORTED -> false
            }
            if (!compatOk) {
                excluded += item.identity
                continue
            }

            val repoApproved = SmartInstallerEngine.normalizeUrl(item.repoUrl) in approvedRepoUrls
            if (item.trust == TrustClassification.UNVERIFIED && !repoApproved) {
                requiresReview += item.identity
                continue
            }

            if (strictMode) {
                val strictExt = NsfwStrictPolicyEngine.classifyExtension(item, strictMode = true)
                if (!strictExt.allowed) {
                    excluded += item.identity
                    continue
                }
                val depCheck = NsfwStrictPolicyEngine.validateDependencies(
                    root = item,
                    resolveDependency = { depId -> extensionsById[depId] ?: extensions.firstOrNull { it.identity == depId } },
                    strictMode = true,
                )
                if (!depCheck.allowed) {
                    excluded += item.identity
                    continue
                }
            }

            val activeSafetyPolicy = profile.adultContentPolicy.safetyPolicy
            when (item.safety.classification) {
                SafetyClassification.UNKNOWN -> {
                    requiresReview += item.identity
                    continue
                }
                SafetyClassification.EIGHTEEN_PLUS -> {
                    if (!SafetyClassifier.isAllowedByPolicy(SafetyClassification.EIGHTEEN_PLUS, activeSafetyPolicy)) {
                        excluded += item.identity
                        continue
                    }
                }
                SafetyClassification.NSFW -> {
                    if (!SafetyClassifier.isAllowedByPolicy(SafetyClassification.NSFW, activeSafetyPolicy)) {
                        excluded += item.identity
                        continue
                    }
                }
                SafetyClassification.SAFE -> Unit
            }

            if (effectiveCategories.isNotEmpty()) {
                val matched = InstallerCatalogs.matchesExtensionCategories(
                    effectiveCategories,
                    item.categories,
                    item.safety.classification,
                )
                if (!matched) {
                    if (item.categories.isEmpty() && !InstallerCatalogs.isAdultOnlyCategorySelection(effectiveCategories)) {
                        requiresReview += item.identity
                    } else {
                        excluded += item.identity
                    }
                    continue
                }
            }

            if (effectiveLanguages.isNotEmpty()) {
                if (item.normalizedLanguage.isBlank()) {
                    requiresReview += item.identity
                    continue
                }
                val langOk = item.normalizedLanguage in effectiveLanguages ||
                    item.normalizedLanguage == "multi" ||
                    (profile.effectivePrioritizeIndianRegional && item.regionalTags.isNotEmpty())
                if (!langOk) {
                    excluded += item.identity
                    continue
                }
            }

            autoSelected += item.identity
        }

        val validIdentities = unique.map { it.identity }.toSet()
        val finalSelected = ((autoSelected - manualDeselectedIdentities) + manualSelectedIdentities)
            .intersect(validIdentities)

        return ExtensionAutoSelectResult(
            autoSelectedIdentities = autoSelected,
            finalSelectedIdentities = finalSelected,
            requiresReviewIdentities = requiresReview,
            excludedIdentities = excluded,
            alreadyInstalledCount = alreadyInstalledCount,
            updatesAvailableCount = updatesAvailableCount,
        )
    }

    // endregion
}
