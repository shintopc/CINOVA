/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer.installer

import android.content.Context
import com.shintopc.cinova.online.AdultContent
import com.shintopc.cinova.online.ExtensionManager
import com.shintopc.cinova.online.OnlineRepository
import com.shintopc.cinova.profiles.Profiles
import com.shintopc.cinova.sources.directory.SourceEcosystem
import com.shintopc.cinova.sources.directory.TrustClassification
import com.shintopc.cinova.sources.ecosystem.EcosystemRegistry
import com.shintopc.cinova.sources.js.JsSources
import com.shintopc.cinova.sources.stremio.StremioAddons
import com.shintopc.cinova.sources.tachiyomi.TachiyomiExtensions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Centralized, fail-closed NSFW Strict Mode policy engine across CINOVA Smart Installer
 * and all extension/repository installation & runtime activation pathways.
 */
object NsfwStrictPolicyEngine {

    const val STRICT_MODE_BANNER_TITLE = "NSFW Protection: STRICT MODE ENABLED"
    const val STRICT_MODE_BANNER_SUBTITLE =
        "Adult and NSFW repositories and extensions are completely blocked. Unknown or unverified extensions cannot be installed."

    private const val CACHE_TTL_MS = 5 * 60_000L

    data class RepositoryClassification(
        val allowed: Boolean,
        val classification: SafetyClassification,
        val reason: String,
        val signals: List<String> = emptyList(),
    )

    data class ExtensionClassification(
        val allowed: Boolean,
        val safety: SafetyResult,
        val reason: String,
    )

    data class DependencyValidationResult(
        val allowed: Boolean,
        val blockedDependencies: List<String> = emptyList(),
        val reason: String? = null,
    )

    data class BlockedItemRecord(
        val identity: String,
        val name: String,
        val kind: String,
        val classification: SafetyClassification,
        val reason: String,
        val source: String,
        val ecosystem: SourceEcosystem? = null,
        val status: String = "BLOCKED",
        val timestamp: Long = System.currentTimeMillis(),
    )

    data class InstallationGateResult(
        val allowedItems: List<SmartExtensionItem>,
        val blockedItems: List<BlockedItemRecord>,
    )

    private data class CachedEntry<T>(val value: T, val createdAt: Long = System.currentTimeMillis())

    private val repoCache = ConcurrentHashMap<String, CachedEntry<RepositoryClassification>>()
    private val extCache = ConcurrentHashMap<String, CachedEntry<ExtensionClassification>>()

    private val _strictModeActive = MutableStateFlow(false)
    val strictModeActive: StateFlow<Boolean> = _strictModeActive.asStateFlow()

    private val _blockedItems = MutableStateFlow<List<BlockedItemRecord>>(emptyList())
    val blockedItems: StateFlow<List<BlockedItemRecord>> = _blockedItems.asStateFlow()

    private val nsfwCategoryOrTagRegex = Regex(
        """(?i)(?:^|[\s,;|/_-])(nsfw|18\+|adult|porn|xxx|hentai|erotic|jav|ecchi|rule34|nhentai|hanime|uncensored|sex|explicit)(?:$|[\s,;|/_-])""",
    )

    fun invalidateCache() {
        repoCache.clear()
        extCache.clear()
    }

    fun syncFromActiveProfile(profile: InstallerProfile) {
        val next = profile.nsfwStrictMode || Profiles.currentContentMode() == Profiles.ContentMode.STRICT_BLOCK
        if (_strictModeActive.value != next) {
            invalidateCache()
        }
        _strictModeActive.value = next
    }

    /**
     * Authoritative check for whether NSFW Strict Mode is active.
     */
    fun isNsfwStrictModeEnabled(context: Context? = null, profile: InstallerProfile? = null): Boolean {
        if (profile != null) {
            return profile.nsfwStrictMode || Profiles.currentContentMode() == Profiles.ContentMode.STRICT_BLOCK
        }
        if (context != null) {
            runCatching {
                val currentPid = Profiles.currentId(context)
                if (SmartInstallerProfilesStore.state.value.profileId != currentPid) {
                    SmartInstallerProfilesStore.loadForProfile(context, currentPid)
                }
            }
        }
        val active = SmartInstallerProfilesStore.activeProfile()
        val enabled = active.nsfwStrictMode || Profiles.currentContentMode() == Profiles.ContentMode.STRICT_BLOCK
        _strictModeActive.value = enabled
        return enabled
    }

    // region Layer 1 – Repository Classification

    fun classifyRepository(
        repo: SmartRepoItem,
        strictMode: Boolean = isNsfwStrictModeEnabled(),
        hasNsfwExtensions: Boolean = false,
        classificationFailed: Boolean = false,
    ): RepositoryClassification {
        val cacheKey = "${repo.ecosystem.name}|${repo.url}|$strictMode|$hasNsfwExtensions|$classificationFailed"
        val cached = repoCache[cacheKey]
        if (cached != null && (System.currentTimeMillis() - cached.createdAt) < CACHE_TTL_MS) {
            return cached.value
        }
        val computed = classifyRepositoryMetadata(
            url = repo.url,
            name = repo.name,
            description = repo.description,
            categories = repo.regionalTags,
            tags = repo.regionalTags,
            adultOnly = repo.adultOnly,
            trust = repo.trust,
            hasNsfwExtensions = hasNsfwExtensions,
            strictMode = strictMode,
            classificationFailed = classificationFailed,
        )
        repoCache[cacheKey] = CachedEntry(computed)
        return computed
    }

    fun classifyRepositoryMetadata(
        url: String,
        name: String,
        description: String = "",
        categories: List<String> = emptyList(),
        tags: List<String> = emptyList(),
        adultOnly: Boolean = false,
        trust: TrustClassification = TrustClassification.COMMUNITY,
        hasNsfwExtensions: Boolean = false,
        strictMode: Boolean = isNsfwStrictModeEnabled(),
        classificationFailed: Boolean = false,
    ): RepositoryClassification {
        if (classificationFailed) {
            return RepositoryClassification(
                allowed = !strictMode,
                classification = SafetyClassification.UNKNOWN,
                reason = "Repository classification failed; rejected by fail-closed NSFW Strict Mode.",
                signals = listOf("classification_failure"),
            )
        }

        val signals = mutableListOf<String>()
        if (adultOnly) signals += "adultOnly_flag"
        if (hasNsfwExtensions) signals += "contains_nsfw_extensions"
        if (AdultContent.isNsfwRepo(url, name, description, adultOnly)) signals += "nsfw_repo_match"
        if (AdultContent.hasAdultKeyword(url)) signals += "adult_url_keyword"
        if (AdultContent.hasAdultKeyword(name)) signals += "adult_name_keyword"
        if (AdultContent.hasAdultKeyword(description)) signals += "adult_description_keyword"
        if ((categories + tags).any { nsfwCategoryOrTagRegex.containsMatchIn(it) || AdultContent.hasAdultKeyword(it) }) {
            signals += "adult_category_or_tag"
        }

        if (signals.isNotEmpty()) {
            val is18Only = adultOnly && signals.none { it == "contains_nsfw_extensions" || it == "adult_url_keyword" || it == "adult_name_keyword" }
            val cls = if (is18Only) SafetyClassification.EIGHTEEN_PLUS else SafetyClassification.NSFW
            return RepositoryClassification(
                allowed = !strictMode,
                classification = cls,
                reason = "Blocked repository (${signals.joinToString(", ")})",
                signals = signals,
            )
        }

        if (trust == TrustClassification.UNVERIFIED || trust == TrustClassification.UNAVAILABLE) {
            return RepositoryClassification(
                allowed = !strictMode,
                classification = SafetyClassification.UNKNOWN,
                reason = "Unverified or unavailable repository trust (${trust.label}); blocked in NSFW Strict Mode.",
                signals = listOf("unverified_trust"),
            )
        }

        if (name.isBlank() && description.isBlank()) {
            return RepositoryClassification(
                allowed = !strictMode,
                classification = SafetyClassification.UNKNOWN,
                reason = "Missing repository metadata; blocked in NSFW Strict Mode.",
                signals = listOf("missing_metadata"),
            )
        }

        return RepositoryClassification(
            allowed = true,
            classification = SafetyClassification.SAFE,
            reason = "Verified non-NSFW repository.",
            signals = emptyList(),
        )
    }

    // endregion

    // region Layer 2 – Extension-Level Validation

    fun classifyExtension(
        item: SmartExtensionItem,
        strictMode: Boolean = isNsfwStrictModeEnabled(),
        classificationFailed: Boolean = false,
    ): ExtensionClassification {
        val cacheKey = "${item.identity}|${item.versionCode}|$strictMode|$classificationFailed"
        val cached = extCache[cacheKey]
        if (cached != null && (System.currentTimeMillis() - cached.createdAt) < CACHE_TTL_MS) {
            return cached.value
        }
        val computed = computeExtensionClassification(item, strictMode, classificationFailed)
        extCache[cacheKey] = CachedEntry(computed)
        return computed
    }

    private fun computeExtensionClassification(
        item: SmartExtensionItem,
        strictMode: Boolean,
        classificationFailed: Boolean,
    ): ExtensionClassification {
        if (classificationFailed) {
            val safety = SafetyResult(
                SafetyClassification.UNKNOWN,
                "Extension classification failed; rejected by fail-closed NSFW Strict Mode.",
            )
            return ExtensionClassification(allowed = !strictMode, safety = safety, reason = safety.reason)
        }

        // Re-inspect all available signals (never trust generic categories alone).
        val tagOrCatAdult = (item.categories + item.regionalTags).any {
            nsfwCategoryOrTagRegex.containsMatchIn(it) || AdultContent.hasAdultKeyword(it)
        }
        val urlOrIdAdult = AdultContent.hasAdultKeyword(item.repoUrl) ||
            AdultContent.hasAdultKeyword(item.rawId) ||
            AdultContent.hasAdultKeyword(item.identity) ||
            AdultContent.isNsfwRepo(item.repoUrl, item.repoName, null, false)

        val effectiveSafety = when {
            item.safety.classification == SafetyClassification.NSFW -> item.safety
            urlOrIdAdult || tagOrCatAdult -> SafetyResult(
                SafetyClassification.NSFW,
                "NSFW/adult indicator detected in extension URL, ID, category, or tags.",
                conflictingMetadata = item.safety.classification == SafetyClassification.SAFE,
            )
            else -> item.safety
        }

        val allowed = when (effectiveSafety.classification) {
            SafetyClassification.SAFE -> true
            SafetyClassification.EIGHTEEN_PLUS,
            SafetyClassification.NSFW,
            SafetyClassification.UNKNOWN,
            -> !strictMode
        }

        return ExtensionClassification(
            allowed = allowed,
            safety = effectiveSafety,
            reason = effectiveSafety.reason,
        )
    }

    fun classifyExtensionInput(
        input: SafetyClassifier.ClassificationInput,
        strictMode: Boolean = isNsfwStrictModeEnabled(),
        sourceUrl: String? = null,
        classificationFailed: Boolean = false,
    ): ExtensionClassification {
        if (classificationFailed) {
            val safety = SafetyResult(
                SafetyClassification.UNKNOWN,
                "Extension classification failed; rejected by fail-closed NSFW Strict Mode.",
            )
            return ExtensionClassification(allowed = !strictMode, safety = safety, reason = safety.reason)
        }

        val base = SafetyClassifier.classify(input)
        val extraAdult = AdultContent.hasAdultKeyword(sourceUrl) ||
            (input.categories + input.tags + input.tvTypesOrTypes).any {
                nsfwCategoryOrTagRegex.containsMatchIn(it) || AdultContent.hasAdultKeyword(it)
            }

        val effective = if (base.classification == SafetyClassification.NSFW) {
            base
        } else if (extraAdult) {
            SafetyResult(
                SafetyClassification.NSFW,
                "NSFW/adult indicator detected in extension source URL, categories, or tags.",
                conflictingMetadata = base.classification == SafetyClassification.SAFE,
            )
        } else {
            base
        }

        val allowed = when (effective.classification) {
            SafetyClassification.SAFE -> true
            SafetyClassification.EIGHTEEN_PLUS,
            SafetyClassification.NSFW,
            SafetyClassification.UNKNOWN,
            -> !strictMode
        }
        return ExtensionClassification(allowed = allowed, safety = effective, reason = effective.reason)
    }

    // endregion

    // region Layer 3 – Dependency Validation

    fun validateDependencies(
        root: SmartExtensionItem,
        resolveDependency: (String) -> SmartExtensionItem?,
        strictMode: Boolean = isNsfwStrictModeEnabled(),
    ): DependencyValidationResult {
        if (!strictMode || root.dependencies.isEmpty()) {
            return DependencyValidationResult(allowed = true)
        }

        val visited = HashSet<String>()
        val queue = ArrayDeque<String>()
        root.dependencies.forEach { if (it.isNotBlank()) queue.addLast(it) }
        val blocked = mutableListOf<String>()

        while (queue.isNotEmpty()) {
            val depId = queue.removeFirst()
            if (!visited.add(depId)) continue

            if (AdultContent.hasAdultKeyword(depId) || nsfwCategoryOrTagRegex.containsMatchIn(depId)) {
                blocked += "$depId (NSFW dependency identifier)"
                continue
            }

            val dep = resolveDependency(depId)
            if (dep == null) {
                blocked += "$depId (unresolved or unverified dependency)"
                continue
            }

            val depEval = computeExtensionClassification(dep, strictMode = true, classificationFailed = false)
            if (!depEval.allowed) {
                blocked += "${dep.name} (${depEval.safety.classification.label}: ${depEval.reason})"
                continue
            }

            dep.dependencies.forEach { next ->
                if (next.isNotBlank() && next !in visited) queue.addLast(next)
            }
        }

        return if (blocked.isEmpty()) {
            DependencyValidationResult(allowed = true)
        } else {
            DependencyValidationResult(
                allowed = false,
                blockedDependencies = blocked,
                reason = "Blocked dependency chain: ${blocked.joinToString("; ")}",
            )
        }
    }

    // endregion

    // region Layer 4 – Installation Gate

    fun validateInstallationRequest(
        items: List<SmartExtensionItem>,
        profile: InstallerProfile,
        resolveDependency: (String) -> SmartExtensionItem? = { null },
        classificationFailures: Set<String> = emptySet(),
        sourceLabel: String = "Smart Installer",
    ): InstallationGateResult {
        val strictMode = isNsfwStrictModeEnabled(profile = profile)
        if (!strictMode) {
            return InstallationGateResult(allowedItems = items, blockedItems = emptyList())
        }

        val allowed = mutableListOf<SmartExtensionItem>()
        val blocked = mutableListOf<BlockedItemRecord>()

        for (item in items) {
            val repoCheck = classifyRepositoryMetadata(
                url = item.repoUrl,
                name = item.repoName,
                trust = item.trust,
                strictMode = true,
            )
            if (!repoCheck.allowed) {
                blocked += BlockedItemRecord(
                    identity = item.identity,
                    name = item.name,
                    kind = "Extension",
                    classification = repoCheck.classification,
                    reason = repoCheck.reason,
                    source = "${item.repoName.ifBlank { item.repoUrl }} ($sourceLabel)",
                    ecosystem = item.ecosystem,
                )
                continue
            }

            // Revalidate fresh (do not trust stale cache at final installation gate).
            val extEval = computeExtensionClassification(
                item = item,
                strictMode = true,
                classificationFailed = item.identity in classificationFailures,
            )
            if (!extEval.allowed) {
                blocked += BlockedItemRecord(
                    identity = item.identity,
                    name = item.name,
                    kind = "Extension",
                    classification = extEval.safety.classification,
                    reason = extEval.reason,
                    source = "${item.repoName.ifBlank { item.repoUrl }} ($sourceLabel)",
                    ecosystem = item.ecosystem,
                )
                continue
            }

            val depCheck = validateDependencies(item, resolveDependency, strictMode = true)
            if (!depCheck.allowed) {
                blocked += BlockedItemRecord(
                    identity = item.identity,
                    name = item.name,
                    kind = "Extension",
                    classification = SafetyClassification.NSFW,
                    reason = depCheck.reason ?: "Blocked by dependency policy",
                    source = "${item.repoName.ifBlank { item.repoUrl }} ($sourceLabel)",
                    ecosystem = item.ecosystem,
                )
                continue
            }

            allowed += item
        }

        if (blocked.isNotEmpty()) {
            recordBlockedItems(blocked)
        }
        return InstallationGateResult(allowedItems = allowed, blockedItems = blocked)
    }

    fun validateRepositoryAddition(
        context: Context,
        url: String,
        name: String = "",
        description: String = "",
        adultOnly: Boolean = false,
        trust: TrustClassification = TrustClassification.UNVERIFIED,
        sourceLabel: String = "Manual repository",
    ): Result<Unit> {
        if (!isNsfwStrictModeEnabled(context)) return Result.success(Unit)
        val res = classifyRepositoryMetadata(
            url = url,
            name = name.ifBlank { url },
            description = description,
            adultOnly = adultOnly,
            trust = trust,
            strictMode = true,
        )
        return if (res.allowed) {
            Result.success(Unit)
        } else {
            recordBlockedItems(
                listOf(
                    BlockedItemRecord(
                        identity = "repo:$url",
                        name = name.ifBlank { url },
                        kind = "Repository",
                        classification = res.classification,
                        reason = res.reason,
                        source = sourceLabel,
                    ),
                ),
            )
            Result.failure(SecurityException("Blocked by NSFW Strict Mode: ${res.reason}"))
        }
    }

    fun validateDirectExtensionInstall(
        context: Context,
        input: SafetyClassifier.ClassificationInput,
        sourceUrl: String? = null,
        sourceLabel: String = "Direct install",
        classificationFailed: Boolean = false,
    ): Result<Unit> {
        if (!isNsfwStrictModeEnabled(context)) return Result.success(Unit)
        val eval = classifyExtensionInput(
            input = input,
            strictMode = true,
            sourceUrl = sourceUrl,
            classificationFailed = classificationFailed,
        )
        return if (eval.allowed) {
            Result.success(Unit)
        } else {
            recordBlockedItems(
                listOf(
                    BlockedItemRecord(
                        identity = "direct:${input.name}:${sourceUrl ?: input.repoUrl}",
                        name = input.name,
                        kind = "Extension",
                        classification = eval.safety.classification,
                        reason = eval.reason,
                        source = sourceLabel,
                    ),
                ),
            )
            Result.failure(SecurityException("Blocked by NSFW Strict Mode: ${eval.reason}"))
        }
    }

    // endregion

    // region Layer 5 – Runtime Enforcement & Existing Extensions

    fun validateRuntimeActivation(
        context: Context,
        input: SafetyClassifier.ClassificationInput,
        sourceUrl: String? = null,
        sourceLabel: String = "Runtime activation",
    ): Result<Unit> {
        if (!isNsfwStrictModeEnabled(context)) return Result.success(Unit)
        val eval = classifyExtensionInput(input = input, strictMode = true, sourceUrl = sourceUrl)
        return if (eval.allowed) {
            Result.success(Unit)
        } else {
            recordBlockedItems(
                listOf(
                    BlockedItemRecord(
                        identity = "runtime:${input.name}:${sourceUrl ?: input.repoUrl}",
                        name = input.name,
                        kind = "Extension",
                        classification = eval.safety.classification,
                        reason = eval.reason,
                        source = sourceLabel,
                        status = "ACTIVATION BLOCKED",
                    ),
                ),
            )
            Result.failure(SecurityException("Runtime activation blocked by NSFW Strict Mode: ${eval.reason}"))
        }
    }

    fun scanInstalledExtensions(context: Context): List<BlockedItemRecord> {
        if (!isNsfwStrictModeEnabled(context)) return emptyList()
        val blocked = mutableListOf<BlockedItemRecord>()

        runCatching {
            ExtensionManager.state.value.installed.forEach { ext ->
                val eval = classifyExtensionInput(
                    SafetyClassifier.ClassificationInput(
                        name = ext.name,
                        description = ext.description,
                        nativeNsfw = ext.tvTypes.any { it.equals("NSFW", true) },
                        tvTypesOrTypes = ext.tvTypes,
                        repoName = ext.repoName,
                        repoUrl = ext.repoUrl,
                        trust = TrustClassification.COMMUNITY,
                    ),
                    strictMode = true,
                    sourceUrl = ext.sourceUrl,
                )
                if (!eval.allowed) {
                    blocked += BlockedItemRecord(
                        identity = ext.key,
                        name = ext.name,
                        kind = "Installed CloudStream Extension",
                        classification = eval.safety.classification,
                        reason = eval.reason,
                        source = ext.repoName.ifBlank { ext.repoUrl },
                        ecosystem = SourceEcosystem.CLOUDSTREAM,
                        status = if (ext.enabled) "DISABLED BY STRICT MODE" else "BLOCKED",
                    )
                }
            }
        }

        runCatching {
            EcosystemRegistry.state.value.installed.forEach { p ->
                val eco = SourceEcosystem.fromKey(p.ecosystem.name)
                val eval = classifyExtensionInput(
                    SafetyClassifier.ClassificationInput(
                        name = p.name,
                        repoUrl = p.repoUrl,
                        trust = TrustClassification.COMMUNITY,
                    ),
                    strictMode = true,
                    sourceUrl = p.repoUrl,
                )
                if (!eval.allowed) {
                    blocked += BlockedItemRecord(
                        identity = p.key,
                        name = p.name,
                        kind = "Installed Script Plugin",
                        classification = eval.safety.classification,
                        reason = eval.reason,
                        source = p.repoUrl,
                        ecosystem = eco,
                        status = "BLOCKED",
                    )
                }
            }
        }

        runCatching {
            JsSources.state.value.installed.forEach { entry ->
                val eval = classifyExtensionInput(
                    SafetyClassifier.ClassificationInput(
                        name = entry.name,
                        nativeNsfw = entry.nsfw,
                        categories = listOf(entry.kindLabel),
                        trust = TrustClassification.COMMUNITY,
                    ),
                    strictMode = true,
                )
                if (!eval.allowed) {
                    blocked += BlockedItemRecord(
                        identity = entry.id,
                        name = entry.name,
                        kind = "Installed Mangayomi JS",
                        classification = eval.safety.classification,
                        reason = eval.reason,
                        source = "Mangayomi JS",
                        ecosystem = SourceEcosystem.MANGAYOMI,
                        status = "BLOCKED",
                    )
                }
            }
        }

        runCatching {
            TachiyomiExtensions.state.value.installed.forEach { ext ->
                val eco = if (ext.kind == TachiyomiExtensions.Kind.ANIME) SourceEcosystem.ANIYOMI else SourceEcosystem.MIHON
                val eval = classifyExtensionInput(
                    SafetyClassifier.ClassificationInput(
                        name = ext.name,
                        nativeNsfw = ext.nsfw,
                        categories = listOf(if (ext.kind == TachiyomiExtensions.Kind.ANIME) "Anime" else "Manga"),
                        trust = if (ext.trusted) TrustClassification.COMMUNITY else TrustClassification.UNVERIFIED,
                    ),
                    strictMode = true,
                )
                if (!eval.allowed) {
                    blocked += BlockedItemRecord(
                        identity = ext.pkg,
                        name = ext.name,
                        kind = "Installed ${eco.label} Extension",
                        classification = eval.safety.classification,
                        reason = eval.reason,
                        source = eco.label,
                        ecosystem = eco,
                        status = "BLOCKED",
                    )
                }
            }
        }

        runCatching {
            StremioAddons.addons.value.forEach { addon ->
                val eval = classifyExtensionInput(
                    SafetyClassifier.ClassificationInput(
                        name = addon.name,
                        description = addon.description,
                        tvTypesOrTypes = addon.types,
                        repoName = addon.name,
                        repoUrl = addon.manifestUrl,
                        trust = TrustClassification.COMMUNITY,
                    ),
                    strictMode = true,
                    sourceUrl = addon.manifestUrl,
                )
                if (!eval.allowed) {
                    blocked += BlockedItemRecord(
                        identity = addon.manifestUrl,
                        name = addon.name,
                        kind = "Installed Stremio Addon",
                        classification = eval.safety.classification,
                        reason = eval.reason,
                        source = addon.manifestUrl,
                        ecosystem = SourceEcosystem.STREMIO,
                        status = "BLOCKED",
                    )
                }
            }
        }

        return blocked
    }

    suspend fun enforceStrictModeOnInstalled(context: Context): List<BlockedItemRecord> {
        if (!isNsfwStrictModeEnabled(context)) return emptyList()
        val blocked = scanInstalledExtensions(context)
        val cloudStreamToDisable = blocked
            .filter { it.ecosystem == SourceEcosystem.CLOUDSTREAM }
            .map { it.identity }
        cloudStreamToDisable.forEach { key ->
            runCatching { ExtensionManager.setEnabled(context, key, false) }
        }
        if (blocked.isNotEmpty()) {
            recordBlockedItems(blocked)
            runCatching { OnlineRepository.clearCaches() }
        }
        return blocked
    }

    // endregion

    // region Profile & Restore Validation

    fun validateImportedProfile(
        profile: InstallerProfile,
        enforceStrictIfActive: Boolean = false,
    ): InstallerProfile {
        val strict = profile.nsfwStrictMode || enforceStrictIfActive
        return if (strict) {
            profile.copy(
                nsfwStrictMode = true,
                adultContentPolicy = AdultContentPolicy.SAFE_ONLY,
                safetyPolicy = SafetyPolicy.STRICT_SAFE,
            )
        } else {
            profile
        }
    }

    fun recordBlockedItems(items: List<BlockedItemRecord>) {
        if (items.isEmpty()) return
        val merged = (items + _blockedItems.value)
            .distinctBy { "${it.kind}:${it.identity}" }
            .take(100)
        _blockedItems.value = merged
    }

    fun clearBlockedReport() {
        _blockedItems.value = emptyList()
    }

    // endregion
}
