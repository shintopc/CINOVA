/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer.installer

import android.content.Context
import com.shintopc.cinova.FeatureFlags
import com.shintopc.cinova.developer.DeveloperMode
import com.shintopc.cinova.developer.DeveloperSetupManager
import com.shintopc.cinova.network.Connectivity
import com.shintopc.cinova.online.ExtensionFormats
import com.shintopc.cinova.online.ExtensionManager
import com.shintopc.cinova.online.ExtensionReview
import com.shintopc.cinova.online.ExtensionSources
import com.shintopc.cinova.online.OnlineErrors
import com.shintopc.cinova.online.OnlineRepository
import com.shintopc.cinova.online.OnlineRuntime
import com.shintopc.cinova.online.RemoteExtension
import com.shintopc.cinova.profiles.Profiles
import com.shintopc.cinova.sources.SourceHub
import com.shintopc.cinova.sources.directory.Compatibility
import com.shintopc.cinova.sources.directory.DirectoryRepo
import com.shintopc.cinova.sources.directory.MySourcesStore
import com.shintopc.cinova.sources.directory.SourceDirectoryCatalog
import com.shintopc.cinova.sources.directory.SourceEcosystem
import com.shintopc.cinova.sources.directory.SyncStatus
import com.shintopc.cinova.sources.directory.TrustClassification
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Multi-ecosystem Smart Installer engine.
 *
 * Provides unified repository discovery, individual extension selection, safety classification,
 * profile filtering, final review enforcement, and routed installation across CINOVA's existing
 * ecosystem-specific managers without replacing or breaking their architecture.
 */
object SmartInstallerEngine {

    private val installMutex = Mutex()
    private val _installState = MutableStateFlow(SmartInstallState())
    val installState: StateFlow<SmartInstallState> = _installState.asStateFlow()

    /** Ecosystems genuinely supported by CINOVA's runtime managers. */
    fun supportedEcosystems(context: Context): List<SourceEcosystem> = buildList {
        add(SourceEcosystem.CLOUDSTREAM)
        if (FeatureFlags.on(context, SkyStreamAdapter.flag)) add(SourceEcosystem.SKYSTREAM)
        if (FeatureFlags.on(context, NuvioAdapter.flag)) add(SourceEcosystem.NUVIO)
        if (FeatureFlags.on(context, HikariAdapter.flag)) add(SourceEcosystem.HIKARI)
        if (FeatureFlags.on(context, VegaAdapter.flag)) add(SourceEcosystem.VEGA)
        if (FeatureFlags.on(context, ZangetsuAdapter.flag)) add(SourceEcosystem.ZANGETSU)
        add(SourceEcosystem.STREMIO)
        add(SourceEcosystem.MANGAYOMI)
        add(SourceEcosystem.ANIYOMI)
        add(SourceEcosystem.MIHON)
    }

    fun normalizeUrl(url: String): String = url.trim().trimEnd('/').lowercase()

    fun stableIdentity(ecosystem: SourceEcosystem, repoUrl: String, rawId: String): String =
        "${ecosystem.name.lowercase()}:${normalizeUrl(repoUrl)}#${rawId.trim()}"

    /**
     * Loads unified repository metadata across [SourceDirectoryCatalog], [MySourcesStore],
     * and all underlying ecosystem managers.
     */
    suspend fun loadRepositories(context: Context, force: Boolean = false): List<SmartRepoItem> =
        withContext(Dispatchers.IO) {
            if (!DeveloperMode.isEnabled(context)) return@withContext emptyList()
            ExtensionManager.ensureLoaded(context)
            MySourcesStore.start(context.applicationContext)
            SourceDirectoryCatalog.load(context.applicationContext, force = force)
            DeveloperSetupManager.loadBuiltInCatalog(context, force = force)

            val supported = supportedEcosystems(context).toSet()
            val dirRepos = (SourceDirectoryCatalog.state.value as? SourceDirectoryCatalog.State.Ready)?.repos
                ?: SourceDirectoryCatalog.seedRepos()
            val dirByUrl = dirRepos.associateBy { normalizeUrl(it.url) }
            val mySourcesByUrl = MySourcesStore.sources.value.associateBy { normalizeUrl(it.url) }
            val devRepoStatusByUrl = DeveloperSetupManager.repoStatuses.value.associateBy { normalizeUrl(it.url) }

            val installedByRepo = installedCountByRepo()
            val addedUrls = collectAddedRepoUrls()

            val result = LinkedHashMap<String, SmartRepoItem>()

            // 1. Directory repositories (prebuilt + remote catalog)
            dirRepos.filter { it.ecosystem in supported }.forEach { d ->
                val key = normalizeUrl(d.url)
                val my = mySourcesByUrl[key]
                val devStatus = devRepoStatusByUrl[key]
                val isAdded = key in addedUrls || my != null
                result[key] = SmartRepoItem(
                    url = d.url,
                    name = d.name,
                    ecosystem = d.ecosystem,
                    developer = d.developer,
                    description = d.description,
                    extensionCount = devStatus?.extensionCount?.takeIf { it > 0 } ?: my?.addonCount ?: d.addonCount,
                    installedCount = installedByRepo[key] ?: 0,
                    compatibility = my?.compatibility ?: d.compatibility,
                    compatibilityNote = my?.compatibilityNote ?: d.compatibilityNote,
                    trust = d.trust,
                    updatedAt = d.updatedAt,
                    lastVerifiedAt = d.lastVerifiedAt,
                    languages = d.languages.map { SafetyClassifier.normalizeLanguage(it) }.filter { it.isNotBlank() }.distinct(),
                    regionalTags = d.tags,
                    adultOnly = d.adultOnly,
                    isAdded = isAdded,
                    isBuiltIn = true,
                    syncStatus = my?.status ?: when (devStatus?.available) {
                        true -> SyncStatus.SYNCED
                        false -> SyncStatus.ERROR
                        null -> null
                    },
                    syncError = my?.lastSyncError ?: devStatus?.error,
                    directoryRepo = d,
                )
            }

            // 2. Added repositories not in the directory
            mySourcesByUrl.values.filter { it.ecosystem in supported }.forEach { my ->
                val key = normalizeUrl(my.url)
                if (key !in result) {
                    result[key] = SmartRepoItem(
                        url = my.url,
                        name = my.name,
                        ecosystem = my.ecosystem,
                        developer = if (my.isThirdParty) "Third-party" else "Official",
                        description = my.compatibilityNote ?: "${my.ecosystem.label} repository",
                        extensionCount = my.addonCount,
                        installedCount = installedByRepo[key] ?: 0,
                        compatibility = my.compatibility,
                        compatibilityNote = my.compatibilityNote,
                        trust = if (my.isThirdParty) TrustClassification.COMMUNITY else TrustClassification.OFFICIAL,
                        updatedAt = my.lastSyncedAt,
                        lastVerifiedAt = my.lastSyncedAt,
                        isAdded = true,
                        isBuiltIn = false,
                        syncStatus = my.status,
                        syncError = my.lastSyncError,
                    )
                }
            }

            // 3. Direct manager repos not yet reconciled
            collectManagerRepos(supported).forEach { (key, item) ->
                if (key !in result) {
                    val dir = dirByUrl[key]
                    result[key] = item.copy(
                        installedCount = installedByRepo[key] ?: 0,
                        directoryRepo = dir,
                    )
                }
            }

            result.values.sortedWith(
                compareByDescending<SmartRepoItem> { it.isAdded }
                    .thenBy { it.ecosystem.ordinal }
                    .thenBy { it.name.lowercase() },
            )
        }

    /**
     * Fetches and classifies individual extensions from a single [repo].
     * Returns all extensions including incompatible, already-installed, and UNKNOWN/18+/NSFW
     * so the UI and backend policy can display and enforce them transparently.
     */
    suspend fun loadExtensionsForRepo(
        context: Context,
        repo: SmartRepoItem,
        force: Boolean = false,
    ): Result<List<SmartExtensionItem>> = withContext(Dispatchers.IO) {
        if (!DeveloperMode.isEnabled(context)) {
            return@withContext Result.failure(IllegalStateException("Developer Mode is locked."))
        }
        runCatching {
            when (repo.ecosystem) {
                SourceEcosystem.CLOUDSTREAM -> loadCloudStreamRepoExtensions(context, repo, force)
                SourceEcosystem.VEGA,
                SourceEcosystem.NUVIO,
                SourceEcosystem.SKYSTREAM,
                SourceEcosystem.HIKARI,
                SourceEcosystem.ZANGETSU,
                -> loadScriptRepoExtensions(context, repo)
                SourceEcosystem.MANGAYOMI -> loadMangayomiRepoExtensions(context, repo)
                SourceEcosystem.ANIYOMI -> loadTachiyomiRepoExtensions(context, repo, TachiyomiExtensions.Kind.ANIME)
                SourceEcosystem.MIHON -> loadTachiyomiRepoExtensions(context, repo, TachiyomiExtensions.Kind.MANGA)
                SourceEcosystem.STREMIO -> loadStremioRepoExtensions(context, repo)
                SourceEcosystem.UNSUPPORTED -> emptyList()
            }
        }
    }

    private suspend fun loadCloudStreamRepoExtensions(
        context: Context,
        repo: SmartRepoItem,
        force: Boolean,
    ): List<SmartExtensionItem> {
        ExtensionManager.ensureLoaded(context)
        val installedByKey = ExtensionManager.state.value.installed.associateBy { it.key }
        val (_, items) = ExtensionSources.repoPlugins(repo.url, force = force)
        return items.map { remote ->
            val installed = installedByKey[remote.key]
            val isInstalled = installed != null && DeveloperSetupManager.isCorrectlyInstalled(context, installed)
            val updateAvailable = installed != null && remote.version > installed.version
            val compat = when {
                remote.apiVersion > OnlineRuntime.API_VERSION -> Compatibility.UNSUPPORTED
                remote.compatNote != null -> Compatibility.LIMITED
                else -> Compatibility.SUPPORTED
            }
            val compatReason = when {
                remote.apiVersion > OnlineRuntime.API_VERSION -> "Requires app API v${remote.apiVersion} (current: v${OnlineRuntime.API_VERSION})"
                else -> remote.compatNote
            }
            val cats = remote.categories.ifEmpty { ExtensionFormats.categoriesOf(remote.tvTypes) }
            val safety = SafetyClassifier.classify(
                SafetyClassifier.ClassificationInput(
                    name = remote.name,
                    description = remote.description,
                    nativeNsfw = remote.isNsfw,
                    tvTypesOrTypes = remote.tvTypes,
                    categories = cats,
                    tags = repo.regionalTags,
                    repoName = repo.name,
                    repoUrl = repo.url,
                    repoDescription = repo.description,
                    repoAdultOnly = repo.adultOnly,
                    trust = repo.trust,
                ),
            )
            val normLang = SafetyClassifier.normalizeLanguage(remote.language)
            SmartExtensionItem(
                identity = stableIdentity(SourceEcosystem.CLOUDSTREAM, remote.repoUrl, remote.internalName),
                rawId = remote.internalName,
                name = remote.name,
                ecosystem = SourceEcosystem.CLOUDSTREAM,
                repoUrl = remote.repoUrl,
                repoName = remote.repoName.ifBlank { repo.name },
                developer = remote.authors.joinToString(", ").ifBlank { repo.developer },
                description = remote.description,
                version = remote.version.toString(),
                versionCode = remote.version.toLong(),
                language = remote.language,
                normalizedLanguage = normLang,
                categories = cats,
                regionalTags = if (SafetyClassifier.isIndianRegional(normLang, repo.regionalTags, remote.name, remote.description)) listOf("Indian Regional") else emptyList(),
                safety = safety,
                compatibility = compat,
                compatibilityReason = compatReason,
                trust = if (remote.verified) TrustClassification.OFFICIAL else repo.trust,
                installed = isInstalled,
                installedVersion = installed?.version?.toString(),
                updateAvailable = updateAvailable,
                enabled = installed?.enabled,
                iconUrl = remote.iconUrl,
                payload = EcosystemPayload.CloudStream(remote),
            )
        }
    }

    private suspend fun loadScriptRepoExtensions(
        context: Context,
        repo: SmartRepoItem,
    ): List<SmartExtensionItem> {
        val hubEco = toHubEcosystem(repo.ecosystem) ?: return emptyList()
        val adapter = EcosystemRegistry.adapters[hubEco]
        val flagOk = adapter != null && FeatureFlags.on(context, adapter.flag)
        val parsed = EcosystemRegistry.inspect(context, repo.url)
        val registryRepo = EcosystemRegistry.state.value.repos.firstOrNull { normalizeUrl(it.url) == normalizeUrl(repo.url) }
            ?: EcosystemRegistry.Repo(repo.url, hubEco, parsed.name.ifBlank { repo.name }, System.currentTimeMillis())
        val installedMap = EcosystemRegistry.state.value.installed.associateBy { it.id to it.ecosystem }

        return parsed.plugins.map { entry ->
            val installed = installedMap[entry.id to hubEco]
            val compat = when {
                !flagOk -> Compatibility.UNSUPPORTED
                entry.disabled -> Compatibility.UNSUPPORTED
                else -> repo.ecosystem.defaultCompatibility
            }
            val compatReason = when {
                !flagOk -> "${repo.ecosystem.label} runtime is disabled in this build."
                entry.disabled -> "Plugin is marked disabled in the repository manifest."
                else -> repo.compatibilityNote
            }
            val cats = entry.types.ifEmpty { listOf("Video") }
            val safety = SafetyClassifier.classify(
                SafetyClassifier.ClassificationInput(
                    name = entry.name,
                    description = null,
                    nativeNsfw = null,
                    tvTypesOrTypes = entry.types,
                    categories = cats,
                    tags = repo.regionalTags,
                    repoName = repo.name,
                    repoUrl = repo.url,
                    repoDescription = repo.description,
                    repoAdultOnly = repo.adultOnly,
                    trust = repo.trust,
                ),
            )
            val normLang = SafetyClassifier.normalizeLanguage(entry.lang)
            SmartExtensionItem(
                identity = stableIdentity(repo.ecosystem, repo.url, entry.id),
                rawId = entry.id,
                name = entry.name,
                ecosystem = repo.ecosystem,
                repoUrl = repo.url,
                repoName = parsed.name.ifBlank { repo.name },
                developer = repo.developer,
                description = repo.description.takeIf { it.isNotBlank() },
                version = entry.version,
                language = entry.lang,
                normalizedLanguage = normLang,
                categories = cats,
                regionalTags = if (SafetyClassifier.isIndianRegional(normLang, repo.regionalTags, entry.name, repo.description)) listOf("Indian Regional") else emptyList(),
                safety = safety,
                compatibility = compat,
                compatibilityReason = compatReason,
                trust = repo.trust,
                installed = installed != null,
                installedVersion = installed?.version,
                updateAvailable = installed != null && entry.version.isNotBlank() && entry.version != installed.version,
                enabled = if (installed != null) EcosystemRegistry.isRepoEnabled(installed.repoUrl) else null,
                iconUrl = entry.icon,
                payload = EcosystemPayload.Script(registryRepo, entry),
            )
        }
    }

    private suspend fun loadMangayomiRepoExtensions(
        context: Context,
        repo: SmartRepoItem,
    ): List<SmartExtensionItem> {
        val entries = JsSources.fetchIndex(context, repo.url)
        val installedById = JsSources.state.value.installed.associateBy { it.id }
        return entries.map { entry ->
            val installed = installedById[entry.id]
            val compat = if (entry.isJs && entry.itemType in 0..1) Compatibility.SUPPORTED else Compatibility.UNSUPPORTED
            val compatReason = if (compat == Compatibility.UNSUPPORTED) "Only Mangayomi JavaScript anime/manga sources are supported." else null
            val cats = listOf(entry.kindLabel)
            val safety = SafetyClassifier.classify(
                SafetyClassifier.ClassificationInput(
                    name = entry.name,
                    description = null,
                    nativeNsfw = entry.nsfw,
                    tvTypesOrTypes = cats,
                    categories = cats,
                    tags = repo.regionalTags,
                    repoName = repo.name,
                    repoUrl = repo.url,
                    repoDescription = repo.description,
                    repoAdultOnly = repo.adultOnly,
                    trust = repo.trust,
                ),
            )
            val normLang = SafetyClassifier.normalizeLanguage(entry.lang)
            SmartExtensionItem(
                identity = stableIdentity(SourceEcosystem.MANGAYOMI, repo.url, entry.id),
                rawId = entry.id,
                name = entry.name,
                ecosystem = SourceEcosystem.MANGAYOMI,
                repoUrl = repo.url,
                repoName = repo.name,
                developer = repo.developer,
                version = entry.version,
                language = entry.lang,
                normalizedLanguage = normLang,
                categories = cats,
                regionalTags = if (SafetyClassifier.isIndianRegional(normLang, repo.regionalTags, entry.name)) listOf("Indian Regional") else emptyList(),
                safety = safety,
                compatibility = compat,
                compatibilityReason = compatReason,
                trust = repo.trust,
                installed = installed != null,
                installedVersion = installed?.version,
                updateAvailable = installed != null && entry.version.isNotBlank() && entry.version != installed.version,
                enabled = if (installed != null) JsSources.enabled.value else null,
                iconUrl = entry.iconUrl,
                payload = EcosystemPayload.Mangayomi(entry),
            )
        }
    }

    private suspend fun loadTachiyomiRepoExtensions(
        context: Context,
        repo: SmartRepoItem,
        kind: TachiyomiExtensions.Kind,
    ): List<SmartExtensionItem> {
        val tachiRepo = TachiyomiExtensions.Repo(repo.url, kind, repo.name)
        val parsed = TachiyomiExtensions.fetchRepoIndex(context, tachiRepo)
        val effectiveRepo = tachiRepo.copy(
            name = parsed.meta.name.ifBlank { repo.name },
            fingerprint = parsed.meta.fingerprint,
        )
        val installedByPkg = TachiyomiExtensions.state.value.installed.associateBy { it.pkg }
        val eco = if (kind == TachiyomiExtensions.Kind.ANIME) SourceEcosystem.ANIYOMI else SourceEcosystem.MIHON

        return parsed.entries.map { entry ->
            val avail = TachiyomiExtensions.Available(effectiveRepo, entry)
            val installed = installedByPkg[entry.pkg]
            val libNum = entry.lib?.toDoubleOrNull()
            val libCompat = when {
                libNum == null -> Compatibility.SUPPORTED
                kind == TachiyomiExtensions.Kind.ANIME && libNum in 12.0..17.0 -> Compatibility.SUPPORTED
                kind == TachiyomiExtensions.Kind.MANGA && libNum in 1.2..1.6 -> Compatibility.SUPPORTED
                else -> Compatibility.UNSUPPORTED
            }
            val compatReason = if (libCompat == Compatibility.UNSUPPORTED) "Extension library $libNum is not supported." else null
            val cats = listOf(if (kind == TachiyomiExtensions.Kind.ANIME) "Anime" else "Manga")
            val safety = SafetyClassifier.classify(
                SafetyClassifier.ClassificationInput(
                    name = avail.displayName,
                    description = null,
                    nativeNsfw = entry.nsfw > 0,
                    tvTypesOrTypes = cats,
                    categories = cats,
                    tags = repo.regionalTags,
                    repoName = effectiveRepo.name,
                    repoUrl = repo.url,
                    repoDescription = repo.description,
                    repoAdultOnly = repo.adultOnly,
                    trust = repo.trust,
                ),
            )
            val normLang = SafetyClassifier.normalizeLanguage(entry.lang)
            SmartExtensionItem(
                identity = stableIdentity(eco, repo.url, entry.pkg),
                rawId = entry.pkg,
                name = avail.displayName,
                ecosystem = eco,
                repoUrl = repo.url,
                repoName = effectiveRepo.name,
                developer = repo.developer,
                version = entry.version,
                versionCode = entry.code,
                language = entry.lang,
                normalizedLanguage = normLang,
                categories = cats,
                regionalTags = if (SafetyClassifier.isIndianRegional(normLang, repo.regionalTags, avail.displayName)) listOf("Indian Regional") else emptyList(),
                safety = safety,
                compatibility = libCompat,
                compatibilityReason = compatReason,
                trust = repo.trust,
                installed = installed != null,
                installedVersion = installed?.versionName,
                updateAvailable = installed != null && entry.code > installed.versionCode,
                enabled = installed != null,
                iconUrl = avail.iconUrl,
                payload = EcosystemPayload.Tachiyomi(avail),
            )
        }
    }

    private suspend fun loadStremioRepoExtensions(
        context: Context,
        repo: SmartRepoItem,
    ): List<SmartExtensionItem> {
        val addon = StremioAddons.fetchManifest(context, repo.url)
        val installed = StremioAddons.addons.value.firstOrNull { normalizeUrl(it.manifestUrl) == normalizeUrl(repo.url) }
        val safety = SafetyClassifier.classify(
            SafetyClassifier.ClassificationInput(
                name = addon.name,
                description = addon.description,
                nativeNsfw = null,
                tvTypesOrTypes = addon.types,
                categories = addon.types,
                tags = repo.regionalTags,
                repoName = repo.name,
                repoUrl = repo.url,
                repoDescription = repo.description,
                repoAdultOnly = repo.adultOnly,
                trust = repo.trust,
            ),
        )
        return listOf(
            SmartExtensionItem(
                identity = stableIdentity(SourceEcosystem.STREMIO, addon.manifestUrl, addon.id),
                rawId = addon.manifestUrl,
                name = addon.name,
                ecosystem = SourceEcosystem.STREMIO,
                repoUrl = addon.manifestUrl,
                repoName = repo.name,
                developer = repo.developer,
                description = addon.description,
                version = addon.version,
                language = repo.languages.firstOrNull(),
                normalizedLanguage = SafetyClassifier.normalizeLanguage(repo.languages.firstOrNull()),
                categories = addon.types,
                safety = safety,
                compatibility = Compatibility.SUPPORTED,
                trust = repo.trust,
                installed = installed != null,
                installedVersion = installed?.version,
                updateAvailable = installed != null && addon.version.isNotBlank() && addon.version != installed.version,
                enabled = if (installed != null) StremioAddons.enabled.value else null,
                iconUrl = addon.logo,
                payload = EcosystemPayload.Stremio(addon.manifestUrl, addon.name),
            ),
        )
    }

    /**
     * Pure backend validation and review breakdown.
     *
     * Enforces:
     * - Duplicate removal by stable [SmartExtensionItem.identity]
     * - Compatibility validation
     * - Safety policy enforcement (cannot be bypassed by UI)
     * - Explicit manual review approval for [SafetyClassification.UNKNOWN]
     */
    fun buildReviewSummary(
        selectedItems: List<SmartExtensionItem>,
        approvedUnknownIdentities: Set<String>,
        policy: SafetyPolicy,
        includeLimitedCompatibility: Boolean = true,
        nsfwStrictMode: Boolean = false,
        resolveDependency: ((String) -> SmartExtensionItem?)? = null,
    ): ReviewSummary {
        val distinct = selectedItems.distinctBy { it.identity }
        val duplicatesRemoved = (selectedItems.size - distinct.size).coerceAtLeast(0)
        val byId = distinct.associateBy { it.rawId }
        val depResolver: (String) -> SmartExtensionItem? = resolveDependency
            ?: { id -> byId[id] ?: distinct.firstOrNull { it.identity == id } }

        val eligibleSafe = mutableListOf<SmartExtensionItem>()
        val requiresReview = mutableListOf<SmartExtensionItem>()
        val excluded18Plus = mutableListOf<SmartExtensionItem>()
        val excludedNsfw = mutableListOf<SmartExtensionItem>()
        val incompatible = mutableListOf<SmartExtensionItem>()
        val alreadyInstalled = mutableListOf<SmartExtensionItem>()
        val updatesAvailable = mutableListOf<SmartExtensionItem>()
        val unknownMetadata = mutableListOf<SmartExtensionItem>()
        val approvedToInstall = mutableListOf<SmartExtensionItem>()

        for (item in distinct) {
            if (item.isUnknownLanguage || item.safety.classification == SafetyClassification.UNKNOWN || item.trust == TrustClassification.UNVERIFIED) {
                unknownMetadata += item
            }

            if (item.installed && !item.updateAvailable) {
                alreadyInstalled += item
                continue
            }
            if (item.installed && item.updateAvailable) {
                updatesAvailable += item
            }

            val compatOk = when (item.compatibility) {
                Compatibility.SUPPORTED -> true
                Compatibility.LIMITED -> includeLimitedCompatibility
                Compatibility.UNSUPPORTED -> false
            }
            if (!compatOk) {
                incompatible += item
                continue
            }

            if (nsfwStrictMode) {
                val repoCheck = NsfwStrictPolicyEngine.classifyRepositoryMetadata(
                    url = item.repoUrl,
                    name = item.repoName,
                    trust = item.trust,
                    strictMode = true,
                )
                val extCheck = NsfwStrictPolicyEngine.classifyExtension(item, strictMode = true)
                val depCheck = NsfwStrictPolicyEngine.validateDependencies(item, depResolver, strictMode = true)
                if (!repoCheck.allowed || !extCheck.allowed || !depCheck.allowed) {
                    if (extCheck.safety.classification == SafetyClassification.EIGHTEEN_PLUS) {
                        excluded18Plus += item
                    } else {
                        excludedNsfw += item
                    }
                    continue
                }
                eligibleSafe += item
                approvedToInstall += item
                continue
            }

            when (item.safety.classification) {
                SafetyClassification.SAFE -> {
                    eligibleSafe += item
                    approvedToInstall += item
                }
                SafetyClassification.EIGHTEEN_PLUS -> {
                    if (SafetyClassifier.isAllowedByPolicy(SafetyClassification.EIGHTEEN_PLUS, policy)) {
                        approvedToInstall += item
                    } else {
                        excluded18Plus += item
                    }
                }
                SafetyClassification.NSFW -> {
                    if (SafetyClassifier.isAllowedByPolicy(SafetyClassification.NSFW, policy)) {
                        approvedToInstall += item
                    } else {
                        excludedNsfw += item
                    }
                }
                SafetyClassification.UNKNOWN -> {
                    if (item.identity in approvedUnknownIdentities) {
                        approvedToInstall += item
                    } else {
                        requiresReview += item
                    }
                }
            }
        }

        return ReviewSummary(
            selected = distinct,
            eligibleSafe = eligibleSafe,
            requiresReview = requiresReview,
            excluded18Plus = excluded18Plus,
            excludedNsfw = excludedNsfw,
            incompatible = incompatible,
            alreadyInstalled = alreadyInstalled,
            updatesAvailable = updatesAvailable,
            unknownMetadata = unknownMetadata,
            duplicatesRemoved = duplicatesRemoved,
            approvedToInstall = approvedToInstall,
        )
    }

    /**
     * Installs only validated, policy-approved extensions, grouped by ecosystem and routed to
     * each ecosystem's existing installation manager.
     */
    suspend fun installSelection(
        context: Context,
        selectedItems: List<SmartExtensionItem>,
        approvedUnknownIdentities: Set<String>,
        profile: InstallerProfile,
        onInstallItem: (suspend (SmartExtensionItem) -> Result<Unit>)? = null,
    ): SmartInstallState = withContext(Dispatchers.IO) {
        if (!DeveloperMode.isEnabled(context)) {
            return@withContext SmartInstallState(summaryError = "Developer Mode is locked.")
        }
        if (!installMutex.tryLock()) {
            return@withContext _installState.value
        }
        try {
            if (onInstallItem == null && !Connectivity.isOnline(context)) {
                val offline = SmartInstallState(
                    inProgress = false,
                    summaryError = "No internet connection. Connect and try again.",
                )
                _installState.value = offline
                return@withContext offline
            }

            val strictMode = NsfwStrictPolicyEngine.isNsfwStrictModeEnabled(context, profile)
            val review = buildReviewSummary(
                selectedItems = selectedItems,
                approvedUnknownIdentities = approvedUnknownIdentities,
                policy = profile.safetyPolicy,
                includeLimitedCompatibility = profile.includeLimitedCompatibility,
                nsfwStrictMode = strictMode,
            )

            val gateResult = NsfwStrictPolicyEngine.validateInstallationRequest(
                items = review.approvedToInstall,
                profile = profile,
                resolveDependency = { depId ->
                    selectedItems.firstOrNull { it.rawId == depId || it.identity == depId }
                },
                sourceLabel = "Smart Installer",
            )
            val grouped = gateResult.allowedItems.groupBy { it.ecosystem }
            val initialResults = mutableListOf<InstallItemResult>()

            review.alreadyInstalled.forEach {
                initialResults += InstallItemResult(
                    it.identity, it.name, it.ecosystem, it.repoUrl, it.repoName, it.version,
                    InstallItemStatus.SKIPPED, it.safety.classification, "Already installed",
                )
            }
            review.incompatible.forEach {
                initialResults += InstallItemResult(
                    it.identity, it.name, it.ecosystem, it.repoUrl, it.repoName, it.version,
                    InstallItemStatus.INCOMPATIBLE, it.safety.classification, it.compatibilityReason ?: "Incompatible",
                )
            }
            review.excluded18Plus.forEach {
                initialResults += InstallItemResult(
                    it.identity, it.name, it.ecosystem, it.repoUrl, it.repoName, it.version,
                    InstallItemStatus.SKIPPED, it.safety.classification, "Excluded by ${profile.name} safety policy (18+)",
                )
            }
            review.excludedNsfw.forEach {
                initialResults += InstallItemResult(
                    it.identity, it.name, it.ecosystem, it.repoUrl, it.repoName, it.version,
                    InstallItemStatus.SKIPPED, it.safety.classification, "Excluded by ${profile.name} safety policy (NSFW)",
                )
            }
            gateResult.blockedItems.forEach { b ->
                initialResults += InstallItemResult(
                    b.identity, b.name, b.ecosystem ?: SourceEcosystem.UNSUPPORTED, "", b.source, "",
                    InstallItemStatus.SKIPPED, b.classification, b.reason,
                )
            }
            review.requiresReview.forEach {
                initialResults += InstallItemResult(
                    it.identity, it.name, it.ecosystem, it.repoUrl, it.repoName, it.version,
                    InstallItemStatus.SKIPPED, it.safety.classification, "Requires manual review (UNKNOWN safety)",
                )
            }

            val pendingStartIndex = initialResults.size
            val queue = grouped.entries.sortedBy { it.key.ordinal }.flatMap { it.value }
            queue.forEach {
                initialResults += InstallItemResult(
                    it.identity, it.name, it.ecosystem, it.repoUrl, it.repoName, it.version,
                    InstallItemStatus.PENDING, it.safety.classification,
                )
            }

            val startedAt = System.currentTimeMillis()
            val working = initialResults.toMutableList()
            fun publishProgress(
                inProgress: Boolean,
                cancelled: Boolean = false,
                eco: SourceEcosystem? = null,
                repoName: String? = null,
                extName: String? = null,
                finishedAt: Long = 0L,
            ): SmartInstallState {
                val perEco = working.groupBy { it.ecosystem }.mapValues { (e, list) ->
                    EcosystemInstallProgress(
                        ecosystem = e,
                        total = list.size,
                        completed = list.count { it.status != InstallItemStatus.PENDING && it.status != InstallItemStatus.INSTALLING },
                        installedCount = list.count { it.status == InstallItemStatus.INSTALLED },
                        skippedCount = list.count { it.status == InstallItemStatus.SKIPPED },
                        incompatibleCount = list.count { it.status == InstallItemStatus.INCOMPATIBLE },
                        failedCount = list.count { it.status == InstallItemStatus.FAILED },
                    )
                }
                val s = SmartInstallState(
                    inProgress = inProgress,
                    cancelled = cancelled,
                    currentEcosystem = eco,
                    currentRepoName = repoName,
                    currentExtensionName = extName,
                    items = working.toList(),
                    perEcosystem = perEco,
                    startedAt = startedAt,
                    finishedAt = finishedAt,
                )
                _installState.value = s
                return s
            }

            publishProgress(inProgress = queue.isNotEmpty())

            for (offset in queue.indices) {
                val idx = pendingStartIndex + offset
                val item = queue[offset]

                // Re-validate safety & compatibility before each install.
                val stillAllowed = SafetyClassifier.isAllowedByPolicy(
                    item.safety.classification,
                    profile.safetyPolicy,
                    manuallyApprovedUnknown = item.identity in approvedUnknownIdentities,
                )
                if (!stillAllowed) {
                    working[idx] = working[idx].copy(
                        status = InstallItemStatus.SKIPPED,
                        message = "Blocked by safety policy",
                    )
                    publishProgress(inProgress = true, eco = item.ecosystem, repoName = item.repoName, extName = item.name)
                    continue
                }

                working[idx] = working[idx].copy(status = InstallItemStatus.INSTALLING)
                publishProgress(inProgress = true, eco = item.ecosystem, repoName = item.repoName, extName = item.name)

                val res = try {
                    if (onInstallItem != null) {
                        onInstallItem(item)
                    } else {
                        routeInstallToManager(context, item)
                    }
                } catch (c: CancellationException) {
                    for (rem in idx until working.size) {
                        if (working[rem].status == InstallItemStatus.PENDING || working[rem].status == InstallItemStatus.INSTALLING) {
                            working[rem] = working[rem].copy(status = InstallItemStatus.SKIPPED, message = "Cancelled")
                        }
                    }
                    val cancelledState = publishProgress(
                        inProgress = false,
                        cancelled = true,
                        finishedAt = System.currentTimeMillis(),
                    )
                    recordInstallHistory(context, profile.id, cancelledState)
                    throw c
                } catch (t: Throwable) {
                    Result.failure(t)
                }

                working[idx] = if (res.isSuccess) {
                    working[idx].copy(status = InstallItemStatus.INSTALLED, message = "Installed")
                } else {
                    working[idx].copy(
                        status = InstallItemStatus.FAILED,
                        message = res.exceptionOrNull()?.let { OnlineErrors.friendly(it) } ?: "Installation failed",
                    )
                }
                publishProgress(inProgress = true, eco = item.ecosystem, repoName = item.repoName, extName = item.name)
            }

            if (onInstallItem == null) {
                runCatching { OnlineRepository.clearCaches() }
                runCatching { MySourcesStore.reconcileFromManagers(context.applicationContext) }
            }

            val finished = publishProgress(
                inProgress = false,
                cancelled = false,
                finishedAt = System.currentTimeMillis(),
            )
            recordInstallHistory(context, profile.id, finished)
            finished
        } finally {
            installMutex.unlock()
        }
    }

    internal suspend fun routeInstallToManager(context: Context, item: SmartExtensionItem): Result<Unit> {
        if (NsfwStrictPolicyEngine.isNsfwStrictModeEnabled(context)) {
            val gate = NsfwStrictPolicyEngine.validateInstallationRequest(
                items = listOf(item),
                profile = SmartInstallerProfilesStore.activeProfile(),
                sourceLabel = "SmartInstallerEngine.routeInstallToManager",
            )
            if (gate.blockedItems.isNotEmpty()) {
                return Result.failure(SecurityException(gate.blockedItems.first().reason))
            }
        }
        return when (val payload = item.payload) {
            is EcosystemPayload.CloudStream -> runCatching {
                ExtensionManager.install(context, payload.remote, ExtensionReview.Mode.AUTO)
            }.map { }
            is EcosystemPayload.Script -> {
                EcosystemRegistry.install(context, payload.repo, payload.entry).map { }
            }
            is EcosystemPayload.Mangayomi -> {
                JsSources.install(context, payload.entry)
            }
            is EcosystemPayload.Tachiyomi -> {
                TachiyomiExtensions.install(context, payload.available)
            }
            is EcosystemPayload.Stremio -> {
                StremioAddons.add(context, payload.manifestUrl).map { }
            }
            null -> Result.failure(IllegalStateException("Missing installation payload for ${item.name}"))
        }
    }

    private fun recordInstallHistory(context: Context, installerProfileId: String, state: SmartInstallState) {
        runCatching {
            val pid = Profiles.currentId(context)
            SmartInstallerProfilesStore.recordHistory(
                context = context,
                entry = InstallHistoryEntry(
                    id = UUID.randomUUID().toString().take(12),
                    profileId = pid,
                    installerProfileId = installerProfileId,
                    timestamp = state.finishedAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    total = state.total,
                    installedCount = state.installedCount,
                    skippedCount = state.skippedCount,
                    incompatibleCount = state.incompatibleCount,
                    failedCount = state.failedCount,
                    cancelled = state.cancelled,
                    ecosystems = state.perEcosystem.keys.toList(),
                    failedNames = state.items.filter { it.status == InstallItemStatus.FAILED }.map { it.name },
                ),
                appProfileId = pid,
            )
        }
    }

    // region Installed Extension Management & Safe Repository Removal

    fun listInstalledExtensions(context: Context): List<ManagedInstalledExtension> {
        val csSnap = ExtensionManager.state.value
        val csUpdates = ExtensionManager.updatesFrom(DeveloperSetupManager.builtInExtensions.value)
            .associate { it.first.key to it.second }

        val list = mutableListOf<ManagedInstalledExtension>()

        csSnap.installed.forEach { ext ->
            val info = csSnap.info(ext.key)
            val upd = csUpdates[ext.key]
            list += ManagedInstalledExtension(
                identity = stableIdentity(SourceEcosystem.CLOUDSTREAM, ext.repoUrl, ext.internalName),
                rawId = ext.key,
                name = ext.name,
                ecosystem = SourceEcosystem.CLOUDSTREAM,
                repoUrl = ext.repoUrl,
                repoName = ext.repoName,
                version = "v${ext.version}",
                enabled = ext.enabled,
                supportsEnableToggle = true,
                updateAvailable = upd != null,
                latestVersion = upd?.let { "v${it.version}" },
                compatibility = if (info.error != null) Compatibility.LIMITED else Compatibility.SUPPORTED,
                statusNote = info.error,
                safety = SafetyClassifier.classify(
                    SafetyClassifier.ClassificationInput(
                        name = ext.name,
                        description = ext.description,
                        nativeNsfw = ext.tvTypes.any { it.equals("NSFW", true) },
                        tvTypesOrTypes = ext.tvTypes,
                        repoName = ext.repoName,
                        repoUrl = ext.repoUrl,
                    ),
                ),
            )
        }

        val ecoProblems = EcosystemRegistry.problems.value
        EcosystemRegistry.state.value.installed.forEach { p ->
            val eco = SourceEcosystem.fromKey(p.ecosystem.name)
            list += ManagedInstalledExtension(
                identity = stableIdentity(eco, p.repoUrl, p.id),
                rawId = p.key,
                name = p.name,
                ecosystem = eco,
                repoUrl = p.repoUrl,
                repoName = EcosystemRegistry.state.value.repos.firstOrNull { it.url == p.repoUrl }?.name ?: p.repoUrl,
                version = p.version.ifBlank { "1" },
                enabled = EcosystemRegistry.isRepoEnabled(p.repoUrl),
                supportsEnableToggle = false,
                updateAvailable = false,
                compatibility = eco.defaultCompatibility,
                statusNote = ecoProblems[p.key],
            )
        }

        JsSources.state.value.installed.forEach { entry ->
            list += ManagedInstalledExtension(
                identity = stableIdentity(SourceEcosystem.MANGAYOMI, "", entry.id),
                rawId = entry.id,
                name = entry.name,
                ecosystem = SourceEcosystem.MANGAYOMI,
                repoUrl = "",
                repoName = "Mangayomi JS",
                version = entry.version,
                enabled = JsSources.enabled.value,
                supportsEnableToggle = false,
                updateAvailable = false,
                compatibility = Compatibility.SUPPORTED,
                safety = SafetyClassifier.classify(
                    SafetyClassifier.ClassificationInput(
                        name = entry.name,
                        nativeNsfw = entry.nsfw,
                        categories = listOf(entry.kindLabel),
                    ),
                ),
            )
        }

        TachiyomiExtensions.state.value.installed.forEach { ext ->
            val eco = if (ext.kind == TachiyomiExtensions.Kind.ANIME) SourceEcosystem.ANIYOMI else SourceEcosystem.MIHON
            list += ManagedInstalledExtension(
                identity = stableIdentity(eco, "", ext.pkg),
                rawId = ext.pkg,
                name = ext.name,
                ecosystem = eco,
                repoUrl = "",
                repoName = eco.label,
                version = ext.versionName,
                enabled = ext.trusted && ext.error == null,
                supportsEnableToggle = false,
                updateAvailable = false,
                compatibility = if (ext.error != null) Compatibility.LIMITED else Compatibility.SUPPORTED,
                statusNote = ext.error ?: if (!ext.trusted) "Untrusted signature" else null,
                safety = SafetyClassifier.classify(
                    SafetyClassifier.ClassificationInput(
                        name = ext.name,
                        nativeNsfw = ext.nsfw,
                        categories = listOf(if (ext.kind == TachiyomiExtensions.Kind.ANIME) "Anime" else "Manga"),
                    ),
                ),
            )
        }

        StremioAddons.addons.value.forEach { addon ->
            list += ManagedInstalledExtension(
                identity = stableIdentity(SourceEcosystem.STREMIO, addon.manifestUrl, addon.id),
                rawId = addon.manifestUrl,
                name = addon.name,
                ecosystem = SourceEcosystem.STREMIO,
                repoUrl = addon.manifestUrl,
                repoName = addon.name,
                version = addon.version,
                enabled = StremioAddons.enabled.value,
                supportsEnableToggle = false,
                updateAvailable = false,
                compatibility = Compatibility.SUPPORTED,
                safety = SafetyClassifier.classify(
                    SafetyClassifier.ClassificationInput(
                        name = addon.name,
                        description = addon.description,
                        tvTypesOrTypes = addon.types,
                        repoName = addon.name,
                        repoUrl = addon.manifestUrl,
                    ),
                ),
            )
        }

        return list.sortedWith(compareBy<ManagedInstalledExtension> { it.ecosystem.ordinal }.thenBy { it.name.lowercase() })
    }

    suspend fun toggleExtensionEnabled(context: Context, item: ManagedInstalledExtension, enabled: Boolean) {
        if (!DeveloperMode.isEnabled(context)) return
        if (enabled && NsfwStrictPolicyEngine.isNsfwStrictModeEnabled(context)) {
            val check = NsfwStrictPolicyEngine.validateRuntimeActivation(
                context = context,
                input = SafetyClassifier.ClassificationInput(
                    name = item.name,
                    nativeNsfw = item.safety.classification == SafetyClassification.NSFW,
                    repoName = item.repoName,
                    repoUrl = item.repoUrl,
                    trust = TrustClassification.COMMUNITY,
                ),
                sourceUrl = item.repoUrl,
                sourceLabel = "Managed Extension Enable",
            )
            if (check.isFailure) return
        }
        when (item.ecosystem) {
            SourceEcosystem.CLOUDSTREAM -> ExtensionManager.setEnabled(context, item.rawId, enabled)
            else -> Unit
        }
    }

    /** Uninstalls only the individual extension; never removes its repository. */
    suspend fun uninstallExtension(context: Context, item: ManagedInstalledExtension) {
        if (!DeveloperMode.isEnabled(context)) return
        when (item.ecosystem) {
            SourceEcosystem.CLOUDSTREAM -> ExtensionManager.uninstall(context, item.rawId)
            SourceEcosystem.VEGA,
            SourceEcosystem.NUVIO,
            SourceEcosystem.SKYSTREAM,
            SourceEcosystem.HIKARI,
            SourceEcosystem.ZANGETSU,
            -> EcosystemRegistry.uninstall(context, item.rawId)
            SourceEcosystem.MANGAYOMI -> JsSources.uninstall(context, item.rawId)
            SourceEcosystem.ANIYOMI,
            SourceEcosystem.MIHON,
            -> TachiyomiExtensions.uninstall(context, item.rawId)
            SourceEcosystem.STREMIO -> StremioAddons.remove(context, item.rawId)
            SourceEcosystem.UNSUPPORTED -> Unit
        }
        runCatching { OnlineRepository.clearCaches() }
    }

    fun installedCountForRepo(repoUrl: String, ecosystem: SourceEcosystem): Int {
        val norm = normalizeUrl(repoUrl)
        return when (ecosystem) {
            SourceEcosystem.CLOUDSTREAM ->
                ExtensionManager.state.value.installed.count { normalizeUrl(it.repoUrl) == norm }
            SourceEcosystem.VEGA,
            SourceEcosystem.NUVIO,
            SourceEcosystem.SKYSTREAM,
            SourceEcosystem.HIKARI,
            SourceEcosystem.ZANGETSU,
            -> EcosystemRegistry.state.value.installed.count { normalizeUrl(it.repoUrl) == norm }
            SourceEcosystem.STREMIO ->
                StremioAddons.addons.value.count { normalizeUrl(it.manifestUrl) == norm }
            else -> 0
        }
    }

    fun repoRemovalWarning(repoUrl: String, ecosystem: SourceEcosystem): String {
        val count = installedCountForRepo(repoUrl, ecosystem)
        return when (ecosystem) {
            SourceEcosystem.VEGA,
            SourceEcosystem.NUVIO,
            SourceEcosystem.SKYSTREAM,
            SourceEcosystem.HIKARI,
            SourceEcosystem.ZANGETSU,
            -> "Removing this ${ecosystem.label} repository will also uninstall its $count installed plugin(s) from the current profile. Other profiles keep their own installations."
            SourceEcosystem.STREMIO ->
                "Removing this Stremio addon manifest will remove the addon from the current profile."
            else ->
                "Removing this repository stops future updates from it. The $count extension(s) already installed in this profile will remain installed."
        }
    }

    suspend fun removeRepositorySafely(context: Context, repoUrl: String, ecosystem: SourceEcosystem) {
        if (!DeveloperMode.isEnabled(context)) return
        MySourcesStore.removeSource(context, repoUrl)
        when (ecosystem) {
            SourceEcosystem.CLOUDSTREAM -> ExtensionManager.removeRepository(context, repoUrl)
            SourceEcosystem.VEGA,
            SourceEcosystem.NUVIO,
            SourceEcosystem.SKYSTREAM,
            SourceEcosystem.HIKARI,
            SourceEcosystem.ZANGETSU,
            -> EcosystemRegistry.removeRepo(context, repoUrl)
            SourceEcosystem.MANGAYOMI -> JsSources.removeRepo(context, repoUrl)
            SourceEcosystem.ANIYOMI,
            SourceEcosystem.MIHON,
            -> TachiyomiExtensions.removeRepo(context, repoUrl)
            SourceEcosystem.STREMIO -> StremioAddons.remove(context, repoUrl)
            SourceEcosystem.UNSUPPORTED -> Unit
        }
    }

    // endregion

    // region Helpers

    private fun toHubEcosystem(eco: SourceEcosystem): SourceHub.Ecosystem? = when (eco) {
        SourceEcosystem.VEGA -> SourceHub.Ecosystem.VEGA
        SourceEcosystem.NUVIO -> SourceHub.Ecosystem.NUVIO
        SourceEcosystem.SKYSTREAM -> SourceHub.Ecosystem.SKYSTREAM
        SourceEcosystem.HIKARI -> SourceHub.Ecosystem.HIKARI
        SourceEcosystem.ZANGETSU -> SourceHub.Ecosystem.ZANGETSU
        else -> null
    }

    private fun installedCountByRepo(): Map<String, Int> {
        val counts = HashMap<String, Int>()
        ExtensionManager.state.value.installed.forEach {
            val k = normalizeUrl(it.repoUrl)
            if (k.isNotBlank()) counts[k] = (counts[k] ?: 0) + 1
        }
        EcosystemRegistry.state.value.installed.forEach {
            val k = normalizeUrl(it.repoUrl)
            if (k.isNotBlank()) counts[k] = (counts[k] ?: 0) + 1
        }
        StremioAddons.addons.value.forEach {
            val k = normalizeUrl(it.manifestUrl)
            if (k.isNotBlank()) counts[k] = (counts[k] ?: 0) + 1
        }
        return counts
    }

    private fun collectAddedRepoUrls(): Set<String> = buildSet {
        MySourcesStore.sources.value.forEach { add(normalizeUrl(it.url)) }
        ExtensionManager.state.value.repos.forEach { add(normalizeUrl(it.url)) }
        EcosystemRegistry.state.value.repos.forEach { add(normalizeUrl(it.url)) }
        JsSources.state.value.repos.forEach { add(normalizeUrl(it)) }
        TachiyomiExtensions.state.value.repos.forEach { add(normalizeUrl(it.url)) }
        StremioAddons.addons.value.forEach { add(normalizeUrl(it.manifestUrl)) }
    }

    private fun collectManagerRepos(supported: Set<SourceEcosystem>): Map<String, SmartRepoItem> {
        val out = LinkedHashMap<String, SmartRepoItem>()
        ExtensionManager.state.value.repos.forEach { r ->
            if (SourceEcosystem.CLOUDSTREAM in supported) {
                out[normalizeUrl(r.url)] = SmartRepoItem(
                    url = r.url,
                    name = r.name,
                    ecosystem = SourceEcosystem.CLOUDSTREAM,
                    developer = "User added",
                    description = "CloudStream repository",
                    extensionCount = null,
                    isAdded = true,
                    syncStatus = if (r.enabled) SyncStatus.SYNCED else SyncStatus.DISABLED,
                )
            }
        }
        EcosystemRegistry.state.value.repos.forEach { r ->
            val eco = SourceEcosystem.fromKey(r.ecosystem.name)
            if (eco in supported) {
                out[normalizeUrl(r.url)] = SmartRepoItem(
                    url = r.url,
                    name = r.name,
                    ecosystem = eco,
                    developer = "User added",
                    description = "${eco.label} repository",
                    extensionCount = null,
                    compatibility = eco.defaultCompatibility,
                    isAdded = true,
                    syncStatus = if (EcosystemRegistry.isRepoEnabled(r.url)) SyncStatus.SYNCED else SyncStatus.DISABLED,
                )
            }
        }
        JsSources.state.value.repos.forEach { url ->
            if (SourceEcosystem.MANGAYOMI in supported) {
                out[normalizeUrl(url)] = SmartRepoItem(
                    url = url,
                    name = url.substringBeforeLast('/').substringAfterLast('/').ifBlank { "Mangayomi JS" },
                    ecosystem = SourceEcosystem.MANGAYOMI,
                    developer = "User added",
                    description = "Mangayomi JavaScript repository",
                    extensionCount = null,
                    isAdded = true,
                    syncStatus = if (JsSources.enabled.value) SyncStatus.SYNCED else SyncStatus.DISABLED,
                )
            }
        }
        TachiyomiExtensions.state.value.repos.forEach { r ->
            val eco = if (r.kind == TachiyomiExtensions.Kind.ANIME) SourceEcosystem.ANIYOMI else SourceEcosystem.MIHON
            if (eco in supported) {
                out[normalizeUrl(r.url)] = SmartRepoItem(
                    url = r.url,
                    name = r.name.ifBlank { eco.label },
                    ecosystem = eco,
                    developer = "User added",
                    description = "${eco.label} extension repository",
                    extensionCount = null,
                    isAdded = true,
                    syncStatus = SyncStatus.SYNCED,
                )
            }
        }
        StremioAddons.addons.value.forEach { a ->
            if (SourceEcosystem.STREMIO in supported) {
                out[normalizeUrl(a.manifestUrl)] = SmartRepoItem(
                    url = a.manifestUrl,
                    name = a.name,
                    ecosystem = SourceEcosystem.STREMIO,
                    developer = "Stremio addon",
                    description = a.description,
                    extensionCount = 1,
                    isAdded = true,
                    syncStatus = if (StremioAddons.enabled.value) SyncStatus.SYNCED else SyncStatus.DISABLED,
                )
            }
        }
        return out
    }

    // endregion
}
