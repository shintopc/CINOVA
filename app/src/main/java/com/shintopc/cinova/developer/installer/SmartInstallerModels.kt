/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer.installer

import com.shintopc.cinova.online.RemoteExtension
import com.shintopc.cinova.sources.directory.Compatibility
import com.shintopc.cinova.sources.directory.DirectoryRepo
import com.shintopc.cinova.sources.directory.SourceEcosystem
import com.shintopc.cinova.sources.directory.SyncStatus
import com.shintopc.cinova.sources.directory.TrustClassification
import com.shintopc.cinova.sources.ecosystem.EcosystemRegistry
import com.shintopc.cinova.sources.ecosystem.PluginEntry
import com.shintopc.cinova.sources.js.JsSources
import com.shintopc.cinova.sources.tachiyomi.TachiyomiExtensions

/** Unified safety classification for Smart Installer extensions. */
enum class SafetyClassification(val code: String, val label: String) {
    SAFE("SAFE", "Safe"),
    EIGHTEEN_PLUS("18_PLUS", "18+"),
    NSFW("NSFW", "NSFW"),
    UNKNOWN("UNKNOWN", "Unknown"),
    ;

    companion object {
        fun fromCode(raw: String?): SafetyClassification = when (raw?.trim()?.uppercase()) {
            "SAFE" -> SAFE
            "18_PLUS", "18+", "EIGHTEEN_PLUS" -> EIGHTEEN_PLUS
            "NSFW" -> NSFW
            else -> UNKNOWN
        }
    }
}

data class SafetyResult(
    val classification: SafetyClassification,
    val reason: String,
    val conflictingMetadata: Boolean = false,
)

enum class SafetyPolicy(val label: String, val description: String) {
    STRICT_SAFE(
        "Safe Only (Default)",
        "Allows SAFE extensions only. Excludes 18+ and NSFW. UNKNOWN requires manual review.",
    ),
    ALLOW_18_PLUS(
        "Allow 18+ (Exclude NSFW)",
        "Allows SAFE and 18+ extensions. Excludes explicit NSFW. UNKNOWN requires manual review.",
    ),
    ALLOW_ALL_WITH_REVIEW(
        "Allow All (With Review)",
        "Allows SAFE, 18+, and NSFW. UNKNOWN still requires explicit manual review.",
    ),
}

enum class WizardStage(val stepIndex: Int, val title: String) {
    CONFIGURE(0, "Configure"),
    AUTO_SELECT_REPOS(1, "Repositories"),
    DISCOVER_EXTENSIONS(2, "Discover"),
    AUTO_SELECT_EXTENSIONS(3, "Extensions"),
    REVIEW(4, "Review"),
    INSTALL(5, "Install"),
    RESULTS(6, "Results"),
}

enum class RepoEligibilityCategory(val label: String) {
    AUTO_SELECTED("Automatically Selected"),
    REQUIRES_REVIEW("Requires Review"),
    EXCLUDED("Excluded"),
    ALREADY_ADDED("Already Added"),
    INCOMPATIBLE("Incompatible"),
    UNAVAILABLE("Unavailable"),
}

data class RepoEvaluation(
    val repo: SmartRepoItem,
    val category: RepoEligibilityCategory,
    val reason: String,
    val indianRegionalPriority: Boolean = false,
    val languageMatch: Boolean = false,
)

data class RepoSelectionSummary(
    val evaluations: List<RepoEvaluation> = emptyList(),
    val autoSelected: List<RepoEvaluation> = emptyList(),
    val requiresReview: List<RepoEvaluation> = emptyList(),
    val excluded: List<RepoEvaluation> = emptyList(),
    val alreadyAdded: List<RepoEvaluation> = emptyList(),
    val incompatible: List<RepoEvaluation> = emptyList(),
    val unavailable: List<RepoEvaluation> = emptyList(),
)

data class DiscoveryRepoFailure(
    val repoUrl: String,
    val repoName: String,
    val ecosystem: SourceEcosystem,
    val error: String,
)

data class DiscoveryProgressState(
    val inProgress: Boolean = false,
    val cancelled: Boolean = false,
    val totalRepos: Int = 0,
    val completedRepos: Int = 0,
    val currentRepoName: String? = null,
    val discoveredCount: Int = 0,
    val failures: List<DiscoveryRepoFailure> = emptyList(),
) {
    val failedCount: Int get() = failures.size
    val remainingRepos: Int get() = (totalRepos - completedRepos).coerceAtLeast(0)
    val fraction: Float get() = if (totalRepos == 0) 0f else completedRepos.toFloat() / totalRepos.toFloat()
}

data class ExtensionAutoSelectResult(
    val autoSelectedIdentities: Set<String> = emptySet(),
    val finalSelectedIdentities: Set<String> = emptySet(),
    val requiresReviewIdentities: Set<String> = emptySet(),
    val excludedIdentities: Set<String> = emptySet(),
    val alreadyInstalledCount: Int = 0,
    val updatesAvailableCount: Int = 0,
)

enum class InstallerMode {
    WIZARD,
    REPOSITORIES,
    DASHBOARD,
    INSTALLED,
}

/** Native payload preserved so each ecosystem routes to its own existing manager. */
sealed interface EcosystemPayload {
    data class CloudStream(val remote: RemoteExtension) : EcosystemPayload
    data class Script(val repo: EcosystemRegistry.Repo, val entry: PluginEntry) : EcosystemPayload
    data class Mangayomi(val entry: JsSources.Entry) : EcosystemPayload
    data class Tachiyomi(val available: TachiyomiExtensions.Available) : EcosystemPayload
    data class Stremio(val manifestUrl: String, val name: String) : EcosystemPayload
}

data class SmartExtensionItem(
    val identity: String,
    val rawId: String,
    val name: String,
    val ecosystem: SourceEcosystem,
    val repoUrl: String,
    val repoName: String,
    val developer: String? = null,
    val description: String? = null,
    val version: String = "",
    val versionCode: Long = 0L,
    val language: String? = null,
    val normalizedLanguage: String = "",
    val categories: List<String> = emptyList(),
    val regionalTags: List<String> = emptyList(),
    val safety: SafetyResult,
    val compatibility: Compatibility = ecosystem.defaultCompatibility,
    val compatibilityReason: String? = null,
    val dependencies: List<String> = emptyList(),
    val trust: TrustClassification = TrustClassification.COMMUNITY,
    val installed: Boolean = false,
    val installedVersion: String? = null,
    val updateAvailable: Boolean = false,
    val enabled: Boolean? = null,
    val iconUrl: String? = null,
    val payload: EcosystemPayload? = null,
) {
    val isUnknownLanguage: Boolean get() = normalizedLanguage.isBlank()
    val isCompatible: Boolean get() = compatibility != Compatibility.UNSUPPORTED
    val isEligibleForAutoSelect: Boolean
        get() = (!installed || updateAvailable) && isCompatible && safety.classification == SafetyClassification.SAFE
}

data class SmartRepoItem(
    val url: String,
    val name: String,
    val ecosystem: SourceEcosystem,
    val developer: String,
    val description: String,
    val extensionCount: Int?,
    val installedCount: Int = 0,
    val compatibility: Compatibility = ecosystem.defaultCompatibility,
    val compatibilityNote: String? = null,
    val trust: TrustClassification = TrustClassification.COMMUNITY,
    val updatedAt: Long = 0L,
    val lastVerifiedAt: Long = 0L,
    val languages: List<String> = emptyList(),
    val regionalTags: List<String> = emptyList(),
    val adultOnly: Boolean = false,
    val isAdded: Boolean = false,
    val isBuiltIn: Boolean = false,
    val syncStatus: SyncStatus? = null,
    val syncError: String? = null,
    val directoryRepo: DirectoryRepo? = null,
)

enum class RegionalPriority(val label: String, val description: String) {
    INDIA("India Priority", "Prioritizes Indian regional repositories and ml, en, ta, hi content."),
    INTERNATIONAL("International Priority", "Prioritizes global repositories and selected preferred languages."),
    CUSTOM("Custom Priority", "Prioritizes your custom list of preferred countries and regions."),
}

enum class AdultContentPolicy(val label: String, val description: String, val safetyPolicy: SafetyPolicy) {
    SAFE_ONLY(
        "Safe Only",
        "Exclude 18+ and NSFW extensions. UNKNOWN stays in Review.",
        SafetyPolicy.STRICT_SAFE,
    ),
    INCLUDE_18_PLUS(
        "Include 18+",
        "Allow explicitly classified 18+ extensions. Exclude NSFW. UNKNOWN stays in Review.",
        SafetyPolicy.ALLOW_18_PLUS,
    ),
    COMPLETE(
        "Complete",
        "Include all supported classifications with explicit consent. UNKNOWN still requires manual review.",
        SafetyPolicy.ALLOW_ALL_WITH_REVIEW,
    ),
    ;

    companion object {
        fun fromSafetyPolicy(policy: SafetyPolicy): AdultContentPolicy = when (policy) {
            SafetyPolicy.STRICT_SAFE -> SAFE_ONLY
            SafetyPolicy.ALLOW_18_PLUS -> INCLUDE_18_PLUS
            SafetyPolicy.ALLOW_ALL_WITH_REVIEW -> COMPLETE
        }
    }
}

data class InstallerProfile(
    val id: String,
    val name: String,
    val description: String = "",
    val iconKey: String = "shield",
    val isBuiltIn: Boolean = false,
    val isDefault: Boolean = false,
    val countryCode: String = "IN",
    val preferredLanguages: List<String> = emptyList(),
    val regionalPriority: RegionalPriority = RegionalPriority.INDIA,
    val customPriorityCountries: Set<String> = emptySet(),
    val customPriorityRegions: Set<String> = emptySet(),
    val prioritizeIndianRegional: Boolean = regionalPriority == RegionalPriority.INDIA,
    val categories: Set<String> = emptySet(),
    val ecosystems: Set<SourceEcosystem> = emptySet(),
    val adultContentPolicy: AdultContentPolicy = AdultContentPolicy.SAFE_ONLY,
    val safetyPolicy: SafetyPolicy = adultContentPolicy.safetyPolicy,
    val nsfwStrictMode: Boolean = false,
    val includeLimitedCompatibility: Boolean = true,
    val includeUnverifiedReposInReview: Boolean = true,
    val autoSelectRepositories: Boolean = true,
    val autoDiscoverExtensions: Boolean = true,
    val autoSelectExtensions: Boolean = true,
    val requireReviewBeforeInstall: Boolean = true,
    val version: Int = CURRENT_VERSION,
) {
    val effectivePrioritizeIndianRegional: Boolean
        get() = regionalPriority == RegionalPriority.INDIA ||
            (regionalPriority == RegionalPriority.CUSTOM && ("IN" in customPriorityCountries || "India" in customPriorityRegions)) ||
            prioritizeIndianRegional

    companion object {
        const val CURRENT_VERSION = 2
        const val INDIA_SAFE_ID = "india_safe"
        const val INTERNATIONAL_SAFE_ID = "international_safe"
        val INDIA_PRIORITY_LANGUAGES = listOf("ml", "en", "ta", "hi")

        fun indiaSafe(isDefault: Boolean = true) = InstallerProfile(
            id = INDIA_SAFE_ID,
            name = "India Safe",
            description = "Default safe profile prioritizing Indian regional content (ML, EN, TA, HI).",
            iconKey = "india",
            isBuiltIn = true,
            isDefault = isDefault,
            countryCode = "IN",
            preferredLanguages = INDIA_PRIORITY_LANGUAGES,
            regionalPriority = RegionalPriority.INDIA,
            prioritizeIndianRegional = true,
            categories = setOf("movies"),
            ecosystems = SourceEcosystem.entries.toSet(),
            adultContentPolicy = AdultContentPolicy.SAFE_ONLY,
            safetyPolicy = SafetyPolicy.STRICT_SAFE,
            nsfwStrictMode = true,
            includeLimitedCompatibility = true,
            autoSelectRepositories = true,
            autoDiscoverExtensions = true,
            autoSelectExtensions = true,
            requireReviewBeforeInstall = true,
        )

        fun internationalSafe(isDefault: Boolean = false) = InstallerProfile(
            id = INTERNATIONAL_SAFE_ID,
            name = "International Safe",
            description = "Global safe profile with English priority and strict adult-content exclusion.",
            iconKey = "globe",
            isBuiltIn = true,
            isDefault = isDefault,
            countryCode = "US",
            preferredLanguages = listOf("en"),
            regionalPriority = RegionalPriority.INTERNATIONAL,
            prioritizeIndianRegional = false,
            categories = emptySet(),
            ecosystems = emptySet(),
            adultContentPolicy = AdultContentPolicy.SAFE_ONLY,
            safetyPolicy = SafetyPolicy.STRICT_SAFE,
            includeLimitedCompatibility = true,
            autoSelectRepositories = true,
            autoDiscoverExtensions = true,
            autoSelectExtensions = true,
            requireReviewBeforeInstall = true,
        )
    }
}

data class ReviewSummary(
    val selected: List<SmartExtensionItem> = emptyList(),
    val eligibleSafe: List<SmartExtensionItem> = emptyList(),
    val requiresReview: List<SmartExtensionItem> = emptyList(),
    val excluded18Plus: List<SmartExtensionItem> = emptyList(),
    val excludedNsfw: List<SmartExtensionItem> = emptyList(),
    val incompatible: List<SmartExtensionItem> = emptyList(),
    val alreadyInstalled: List<SmartExtensionItem> = emptyList(),
    val updatesAvailable: List<SmartExtensionItem> = emptyList(),
    val unknownMetadata: List<SmartExtensionItem> = emptyList(),
    val duplicatesRemoved: Int = 0,
    val approvedToInstall: List<SmartExtensionItem> = emptyList(),
)

enum class InstallItemStatus { PENDING, INSTALLING, INSTALLED, SKIPPED, INCOMPATIBLE, FAILED }

data class InstallItemResult(
    val identity: String,
    val name: String,
    val ecosystem: SourceEcosystem,
    val repoUrl: String,
    val repoName: String,
    val version: String,
    val status: InstallItemStatus,
    val safetyClassification: SafetyClassification,
    val message: String? = null,
)

data class EcosystemInstallProgress(
    val ecosystem: SourceEcosystem,
    val total: Int,
    val completed: Int,
    val installedCount: Int,
    val skippedCount: Int,
    val incompatibleCount: Int,
    val failedCount: Int,
) {
    val fraction: Float get() = if (total == 0) 0f else completed.toFloat() / total.toFloat()
}

data class SmartInstallState(
    val inProgress: Boolean = false,
    val cancelled: Boolean = false,
    val currentEcosystem: SourceEcosystem? = null,
    val currentRepoName: String? = null,
    val currentExtensionName: String? = null,
    val items: List<InstallItemResult> = emptyList(),
    val perEcosystem: Map<SourceEcosystem, EcosystemInstallProgress> = emptyMap(),
    val startedAt: Long = 0L,
    val finishedAt: Long = 0L,
    val summaryError: String? = null,
) {
    val total: Int get() = items.size
    val installedCount: Int get() = items.count { it.status == InstallItemStatus.INSTALLED }
    val skippedCount: Int get() = items.count { it.status == InstallItemStatus.SKIPPED }
    val incompatibleCount: Int get() = items.count { it.status == InstallItemStatus.INCOMPATIBLE }
    val failedCount: Int get() = items.count { it.status == InstallItemStatus.FAILED }
    val completedCount: Int get() = installedCount + skippedCount + incompatibleCount + failedCount
    val fraction: Float get() = if (total == 0) 0f else completedCount.toFloat() / total.toFloat()
}

data class InstallHistoryEntry(
    val id: String,
    val profileId: String,
    val installerProfileId: String,
    val timestamp: Long,
    val total: Int,
    val installedCount: Int,
    val skippedCount: Int,
    val incompatibleCount: Int,
    val failedCount: Int,
    val cancelled: Boolean = false,
    val ecosystems: List<SourceEcosystem> = emptyList(),
    val failedNames: List<String> = emptyList(),
)

data class ManagedInstalledExtension(
    val identity: String,
    val rawId: String,
    val name: String,
    val ecosystem: SourceEcosystem,
    val repoUrl: String,
    val repoName: String,
    val version: String,
    val enabled: Boolean?,
    val supportsEnableToggle: Boolean,
    val updateAvailable: Boolean,
    val latestVersion: String? = null,
    val compatibility: Compatibility,
    val statusNote: String? = null,
    val trust: TrustClassification = TrustClassification.COMMUNITY,
    val safety: SafetyResult = SafetyResult(SafetyClassification.UNKNOWN, "Installed extension metadata"),
)

// region Smart Installer 3.0 Capability, Preflight, and Installation Manifest Models

data class EcosystemCapability(
    val ecosystem: SourceEcosystem,
    val runtimeAvailable: Boolean,
    val featureFlagEnabled: Boolean,
    val managerAvailable: Boolean,
    val discoveryCapable: Boolean,
    val installCapable: Boolean,
    val overallStatus: Compatibility,
    val note: String? = null,
) {
    val isReady: Boolean get() = runtimeAvailable && featureFlagEnabled && managerAvailable && installCapable
}

enum class PreflightSeverity { WARNING, BLOCKER }

data class PreflightIssue(
    val severity: PreflightSeverity,
    val code: String,
    val message: String,
    val repoUrl: String? = null,
    val ecosystem: SourceEcosystem? = null,
)

enum class RepoInstallPhaseStatus(val label: String) {
    WAITING("Waiting"),
    VALIDATING("Validating"),
    INSTALLING_REPO("Installing repository"),
    DISCOVERING_EXTENSIONS("Discovering extensions"),
    INSTALLING_EXTENSIONS("Installing extensions"),
    COMPLETED("Completed"),
    FAILED("Failed"),
}

data class ManifestExtensionOp(
    val identity: String,
    val rawId: String,
    val name: String,
    val ecosystem: SourceEcosystem,
    val repoUrl: String,
    val repoName: String,
    val version: String,
    val status: InstallItemStatus,
    val safetyClassification: SafetyClassification,
    val dependencies: List<String> = emptyList(),
    val retryCount: Int = 0,
    val message: String? = null,
    val verifiedInstalled: Boolean = false,
)

data class ManifestRepoOp(
    val repoUrl: String,
    val repoName: String,
    val ecosystem: SourceEcosystem,
    val alreadyAdded: Boolean,
    val operationType: String,
    val status: RepoInstallPhaseStatus = RepoInstallPhaseStatus.WAITING,
    val progressFraction: Float = 0f,
    val discoveredCount: Int = 0,
    val eligibleCount: Int = 0,
    val installedExtensionCount: Int = 0,
    val failedExtensionCount: Int = 0,
    val skippedExtensionCount: Int = 0,
    val retryCount: Int = 0,
    val error: String? = null,
    val extensions: List<ManifestExtensionOp> = emptyList(),
)

enum class OneTapRunPhase(val label: String) {
    IDLE("Ready"),
    PREFLIGHT("Validating profile & repositories"),
    INSTALLING("Installing repositories & extensions"),
    VERIFYING("Verifying installed state"),
    COMPLETED("Completed"),
    COMPLETED_WITH_ISSUES("Completed with issues"),
    CANCELLED("Cancelled"),
    FAILED("Failed"),
}

data class InstallationManifest(
    val runId: String = "",
    val profileId: String = "",
    val profileName: String = "",
    val profileSummary: String = "",
    val phase: OneTapRunPhase = OneTapRunPhase.IDLE,
    val startedAt: Long = 0L,
    val finishedAt: Long = 0L,
    val preflightIssues: List<PreflightIssue> = emptyList(),
    val repos: List<ManifestRepoOp> = emptyList(),
    val selectedEcosystems: List<SourceEcosystem> = emptyList(),
    val verifiedComplete: Boolean = false,
    val summaryError: String? = null,
) {
    val totalRepos: Int get() = repos.size
    val completedRepos: Int get() = repos.count { it.status == RepoInstallPhaseStatus.COMPLETED }
    val failedRepos: Int get() = repos.count { it.status == RepoInstallPhaseStatus.FAILED }
    val finishedRepos: Int get() = completedRepos + failedRepos

    val totalExtensions: Int get() = repos.sumOf { it.extensions.size }
    val installedExtensions: Int get() = repos.sumOf { r -> r.extensions.count { it.status == InstallItemStatus.INSTALLED } }
    val failedExtensions: Int get() = repos.sumOf { r -> r.extensions.count { it.status == InstallItemStatus.FAILED } }
    val skippedExtensions: Int get() = repos.sumOf { r -> r.extensions.count { it.status == InstallItemStatus.SKIPPED || it.status == InstallItemStatus.INCOMPATIBLE } }

    val overallFraction: Float
        get() = when {
            phase == OneTapRunPhase.COMPLETED -> 1f
            repos.isEmpty() -> 0f
            else -> (repos.sumOf { it.progressFraction.toDouble() }.toFloat() / repos.size.toFloat()).coerceIn(0f, 1f)
        }

    val isRunning: Boolean
        get() = phase == OneTapRunPhase.PREFLIGHT || phase == OneTapRunPhase.INSTALLING || phase == OneTapRunPhase.VERIFYING

    val canShowFinalSuccess: Boolean
        get() = phase == OneTapRunPhase.COMPLETED &&
            verifiedComplete &&
            failedRepos == 0 &&
            failedExtensions == 0 &&
            repos.isNotEmpty()
}

// endregion
