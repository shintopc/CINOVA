/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer

import android.content.Context
import com.shintopc.cinova.data.SafeJsonFile
import com.shintopc.cinova.network.Connectivity
import com.shintopc.cinova.online.AdultContent
import com.shintopc.cinova.online.ExtensionFormats
import com.shintopc.cinova.online.ExtensionManager
import com.shintopc.cinova.online.ExtensionMarket
import com.shintopc.cinova.online.ExtensionReview
import com.shintopc.cinova.online.ExtensionSources
import com.shintopc.cinova.online.InstalledExtension
import com.shintopc.cinova.online.OnlineErrors
import com.shintopc.cinova.online.OnlineRepository
import com.shintopc.cinova.online.OnlineRuntime
import com.shintopc.cinova.online.RemoteExtension
import com.shintopc.cinova.profiles.Profiles
import com.shintopc.cinova.sources.SourceHub
import com.shintopc.cinova.sources.directory.DirectoryRepo
import com.shintopc.cinova.sources.directory.MySourcesStore
import com.shintopc.cinova.sources.directory.SourceDirectoryCatalog
import com.shintopc.cinova.sources.directory.SourceEcosystem
import com.shintopc.cinova.sources.ecosystem.EcosystemRegistry
import com.shintopc.cinova.sources.js.JsSources
import com.shintopc.cinova.sources.tachiyomi.TachiyomiExtensions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Developer-only extension & repository management engine.
 *
 * Reuses [ExtensionManager], [ExtensionMarket], [ExtensionSources], and [SourceDirectoryCatalog].
 * All setup progress is persisted per-profile via [SafeJsonFile] so an unexpected app close
 * preserves progress without affecting other profiles or normal users.
 */
object DeveloperSetupManager {

    enum class ItemStatus { PENDING, INSTALLING, INSTALLED, ALREADY_INSTALLED, FAILED, INCOMPATIBLE }

    data class SetupItem(
        val key: String,
        val name: String,
        val repoUrl: String,
        val repoName: String,
        val version: Int,
        val apiVersion: Int,
        val status: ItemStatus,
        val error: String? = null,
    )

    data class SetupProgress(
        val profileId: String = Profiles.DEFAULT,
        val inProgress: Boolean = false,
        val interrupted: Boolean = false,
        val currentExtension: String? = null,
        val items: List<SetupItem> = emptyList(),
        val lastUpdatedAt: Long = 0L,
        val summaryError: String? = null,
    ) {
        val total: Int get() = items.size
        val installedCount: Int get() = items.count { it.status == ItemStatus.INSTALLED }
        val alreadyInstalledCount: Int get() = items.count { it.status == ItemStatus.ALREADY_INSTALLED }
        val failedCount: Int get() = items.count { it.status == ItemStatus.FAILED }
        val incompatibleCount: Int get() = items.count { it.status == ItemStatus.INCOMPATIBLE }
        val completedCount: Int get() = installedCount + alreadyInstalledCount + failedCount + incompatibleCount
        val remainingCount: Int get() = (total - completedCount).coerceAtLeast(0)
        val fraction: Float get() = if (total == 0) 0f else completedCount.toFloat() / total.toFloat()
        val hasFailed: Boolean get() = failedCount > 0
    }

    data class RepoStatus(
        val url: String,
        val name: String,
        val ecosystem: SourceEcosystem,
        val extensionCount: Int = 0,
        val available: Boolean? = null,
        val syncing: Boolean = false,
        val lastCheckedAt: Long = 0L,
        val error: String? = null,
        val adultOnly: Boolean = false,
    )

    data class UpdateItemResult(
        val key: String,
        val name: String,
        val fromVersion: Int,
        val toVersion: Int,
        val success: Boolean,
        val error: String? = null,
    )

    data class UpdateReport(
        val inProgress: Boolean = false,
        val currentExtension: String? = null,
        val checkedCount: Int = 0,
        val results: List<UpdateItemResult> = emptyList(),
        val timestamp: Long = 0L,
        val error: String? = null,
    ) {
        val updatedCount: Int get() = results.count { it.success }
        val failedCount: Int get() = results.count { !it.success }
    }

    data class RepairEntry(
        val key: String,
        val name: String,
        val issue: String,
        val repaired: Boolean,
        val detail: String,
    )

    data class RepairReport(
        val inProgress: Boolean = false,
        val healthyCount: Int = 0,
        val issuesFound: Int = 0,
        val repairedCount: Int = 0,
        val unrecoveredCount: Int = 0,
        val repoChecksOk: Int = 0,
        val repoChecksFailed: Int = 0,
        val entries: List<RepairEntry> = emptyList(),
        val timestamp: Long = 0L,
        val error: String? = null,
    )

    data class RepoExtensionsInstallReport(
        val inProgress: Boolean = false,
        val currentExtension: String? = null,
        val total: Int = 0,
        val completed: Int = 0,
        val installedCount: Int = 0,
        val skippedCount: Int = 0,
        val failedCount: Int = 0,
        val timestamp: Long = 0L,
        val error: String? = null,
    ) {
        val fraction: Float get() = if (total == 0) 0f else completed.toFloat() / total.toFloat()
    }

    private val opMutex = Mutex()
    private val _setup = MutableStateFlow(SetupProgress())
    val setupProgress: StateFlow<SetupProgress> = _setup.asStateFlow()

    private val _repos = MutableStateFlow<List<RepoStatus>>(emptyList())
    val repoStatuses: StateFlow<List<RepoStatus>> = _repos.asStateFlow()

    private val _updateReport = MutableStateFlow(UpdateReport())
    val updateReport: StateFlow<UpdateReport> = _updateReport.asStateFlow()

    private val _repairReport = MutableStateFlow(RepairReport())
    val repairReport: StateFlow<RepairReport> = _repairReport.asStateFlow()

    private val _builtInExtensions = MutableStateFlow<List<RemoteExtension>>(emptyList())
    val builtInExtensions: StateFlow<List<RemoteExtension>> = _builtInExtensions.asStateFlow()

    private val _repoExtInstallReport = MutableStateFlow(RepoExtensionsInstallReport())
    val repoExtInstallReport: StateFlow<RepoExtensionsInstallReport> = _repoExtInstallReport.asStateFlow()

    private fun stateFile(context: Context, profileId: String): File {
        val base = if (profileId == Profiles.DEFAULT) {
            context.applicationContext.filesDir
        } else {
            File(context.applicationContext.filesDir, "profiles/$profileId").apply { mkdirs() }
        }
        return File(base, "developer_setup.json")
    }

    suspend fun loadForCurrentProfile(context: Context) = withContext(Dispatchers.IO) {
        if (!DeveloperMode.isEnabled(context)) return@withContext
        val pid = Profiles.currentId(context)
        val loaded = SafeJsonFile.read(stateFile(context, pid)) { decodeSetup(it, pid) }.value
        val normalized = if (loaded != null && loaded.inProgress) {
            // App closed mid-setup: preserve completed items and reset inProgress so user can resume.
            loaded.copy(
                inProgress = false,
                interrupted = true,
                currentExtension = null,
                items = loaded.items.map { item ->
                    if (item.status == ItemStatus.INSTALLING) item.copy(status = ItemStatus.PENDING) else item
                },
            )
        } else {
            loaded ?: SetupProgress(profileId = pid)
        }
        _setup.value = normalized
    }

    private fun saveSetup(context: Context, progress: SetupProgress) {
        _setup.value = progress
        SafeJsonFile.write(stateFile(context, progress.profileId), encodeSetup(progress))
    }

    /** Loads the configured built-in repositories and their available extensions (Developer Mode only). */
    suspend fun loadBuiltInCatalog(context: Context, force: Boolean = false): List<RemoteExtension> = withContext(Dispatchers.IO) {
        if (!DeveloperMode.isEnabled(context)) return@withContext emptyList()
        ExtensionManager.ensureLoaded(context)
        SourceDirectoryCatalog.load(context.applicationContext, force)
        val dirRepos = (SourceDirectoryCatalog.state.value as? SourceDirectoryCatalog.State.Ready)?.repos
            ?: SourceDirectoryCatalog.seedRepos()
        val available = ExtensionSources.all(context.applicationContext, force = force, includeBuiltIn = true)

        val nsfwOnly = Profiles.currentContentMode() == Profiles.ContentMode.NSFW_ONLY
        val filteredExts = available.items.filter { ext ->
            nsfwOnly || (!ext.isNsfw && !AdultContent.hasAdultKeyword(ext.name))
        }
        _builtInExtensions.value = filteredExts

        val existingByUrl = _repos.value.associateBy { normalizeUrl(it.url) }
        val mergedRepos = buildList {
            val seen = HashSet<String>()
            available.repos.filter { it.origin != "user" }.forEach { r ->
                val key = normalizeUrl(r.url)
                if (seen.add(key)) {
                    val prev = existingByUrl[key]
                    add(
                        RepoStatus(
                            url = r.url,
                            name = r.name,
                            ecosystem = SourceEcosystem.CLOUDSTREAM,
                            extensionCount = r.count,
                            available = prev?.available ?: (r.error == null),
                            lastCheckedAt = prev?.lastCheckedAt ?: r.updated,
                            error = prev?.error ?: r.error,
                            adultOnly = r.adultOnly,
                        ),
                    )
                }
            }
            dirRepos.forEach { d ->
                val key = normalizeUrl(d.url)
                if (seen.add(key)) {
                    val prev = existingByUrl[key]
                    add(
                        RepoStatus(
                            url = d.url,
                            name = d.name,
                            ecosystem = d.ecosystem,
                            extensionCount = prev?.extensionCount ?: 0,
                            available = prev?.available,
                            lastCheckedAt = prev?.lastCheckedAt ?: d.lastVerifiedAt,
                            error = prev?.error,
                            adultOnly = d.adultOnly,
                        ),
                    )
                }
            }
        }.filter { nsfwOnly || !it.adultOnly }

        _repos.value = mergedRepos
        filteredExts
    }

    /** Optional filter for customizing One-Time Setup by content category, language, or 18+. */
    data class SetupFilter(
        val categories: Set<String> = emptySet(),
        val languages: Set<String> = emptySet(),
        val includeNsfw: Boolean = false,
    ) {
        val isAll: Boolean get() = categories.isEmpty() && languages.isEmpty() && !includeNsfw
    }

    private val languageAliases = mapOf(
        "malayalam" to "ml",
        "english" to "en",
        "hindi" to "hi",
        "tamil" to "ta",
        "telugu" to "te",
        "kannada" to "kn",
        "japanese" to "ja",
        "korean" to "ko",
        "spanish" to "es",
    )

    internal fun normalizeLanguage(raw: String?): String {
        val s = raw?.trim()?.lowercase().orEmpty()
        return languageAliases[s] ?: s
    }

    /** Returns true when [remote] matches [filter] and passes backend safety classification. */
    fun matchesFilter(remote: RemoteExtension, filter: SetupFilter): Boolean {
        val safety = com.shintopc.cinova.developer.installer.SafetyClassifier.classify(
            com.shintopc.cinova.developer.installer.SafetyClassifier.ClassificationInput(
                name = remote.name,
                description = remote.description,
                nativeNsfw = remote.isNsfw,
                tvTypesOrTypes = remote.tvTypes,
                categories = remote.categories.ifEmpty { ExtensionFormats.categoriesOf(remote.tvTypes) },
                repoName = remote.repoName,
                repoUrl = remote.repoUrl,
            ),
        )
        if (!filter.includeNsfw && safety.classification != com.shintopc.cinova.developer.installer.SafetyClassification.SAFE) {
            return false
        }
        if (filter.categories.isNotEmpty()) {
            val cats = remote.categories.ifEmpty { ExtensionFormats.categoriesOf(remote.tvTypes) }
            if (cats.none { it in filter.categories }) return false
        }
        if (filter.languages.isNotEmpty()) {
            val lang = normalizeLanguage(remote.language)
            if (lang !in filter.languages) return false
        }
        return true
    }

    /**
     * One-Time Setup: installs missing extensions from CINOVA's built-in repositories for the
     * active profile, skipping extensions already correctly installed.
     */
    suspend fun runOneTimeSetup(
        context: Context,
        retryFailedOnly: Boolean = false,
        filter: SetupFilter = SetupFilter(),
    ): SetupProgress =
        withContext(Dispatchers.IO) {
            if (!DeveloperMode.isEnabled(context)) {
                return@withContext SetupProgress(summaryError = "Developer Mode is locked.")
            }
            if (!opMutex.tryLock()) {
                return@withContext _setup.value
            }
            try {
                ExtensionManager.ensureLoaded(context)
                val pid = Profiles.currentId(context)
                if (!Connectivity.isOnline(context)) {
                    val offline = _setup.value.copy(
                        profileId = pid,
                        inProgress = false,
                        summaryError = "No internet connection. Connect and try again.",
                    )
                    saveSetup(context, offline)
                    return@withContext offline
                }

                val catalogItems = runCatching { loadBuiltInCatalog(context, force = !retryFailedOnly) }
                    .getOrElse { err ->
                        val failed = _setup.value.copy(
                            profileId = pid,
                            inProgress = false,
                            summaryError = OnlineErrors.friendly(err),
                        )
                        saveSetup(context, failed)
                        return@withContext failed
                    }

                val installedMap = ExtensionManager.state.value.installed.associateBy { it.key }
                val previousByKey = _setup.value.items.associateBy { it.key }

                val initialItems = if (retryFailedOnly && _setup.value.items.isNotEmpty()) {
                    _setup.value.items.map { item ->
                        val isHealthy = isCorrectlyInstalled(context, installedMap[item.key])
                        when {
                            isHealthy && item.status != ItemStatus.INSTALLED -> item.copy(status = ItemStatus.ALREADY_INSTALLED, error = null)
                            item.status == ItemStatus.FAILED || item.status == ItemStatus.PENDING -> item.copy(status = ItemStatus.PENDING, error = null)
                            else -> item
                        }
                    }
                } else {
                    catalogItems
                        .filter { matchesFilter(it, filter) }
                        .map { remote ->
                        val installed = installedMap[remote.key]
                        val healthy = isCorrectlyInstalled(context, installed)
                        val status = when {
                            healthy -> ItemStatus.ALREADY_INSTALLED
                            remote.apiVersion > OnlineRuntime.API_VERSION -> ItemStatus.INCOMPATIBLE
                            else -> ItemStatus.PENDING
                        }
                        val err = if (status == ItemStatus.INCOMPATIBLE) "Requires newer app API v${remote.apiVersion}" else null
                        SetupItem(
                            key = remote.key,
                            name = remote.name,
                            repoUrl = remote.repoUrl,
                            repoName = remote.repoName,
                            version = remote.version,
                            apiVersion = remote.apiVersion,
                            status = status,
                            error = err ?: previousByKey[remote.key]?.takeIf { status == ItemStatus.PENDING }?.error,
                        )
                    }
                }

                val remoteByKey = catalogItems.associateBy { it.key }
                var current = SetupProgress(
                    profileId = pid,
                    inProgress = true,
                    interrupted = false,
                    currentExtension = null,
                    items = initialItems,
                    lastUpdatedAt = System.currentTimeMillis(),
                    summaryError = null,
                )
                saveSetup(context, current)

                val workingList = initialItems.toMutableList()
                for (i in workingList.indices) {
                    val item = workingList[i]
                    if (item.status != ItemStatus.PENDING) continue

                    // Re-check right before installing to avoid duplicate work.
                    val latestInstalled = ExtensionManager.state.value.installed.firstOrNull { it.key == item.key }
                    if (isCorrectlyInstalled(context, latestInstalled)) {
                        workingList[i] = item.copy(status = ItemStatus.ALREADY_INSTALLED, error = null)
                        current = current.copy(items = workingList.toList(), lastUpdatedAt = System.currentTimeMillis())
                        saveSetup(context, current)
                        continue
                    }

                    val remote = remoteByKey[item.key]
                    if (remote == null) {
                        workingList[i] = item.copy(status = ItemStatus.FAILED, error = "Extension no longer listed in repository")
                        current = current.copy(items = workingList.toList(), lastUpdatedAt = System.currentTimeMillis())
                        saveSetup(context, current)
                        continue
                    }

                    workingList[i] = item.copy(status = ItemStatus.INSTALLING, error = null)
                    current = current.copy(
                        currentExtension = item.name,
                        items = workingList.toList(),
                        lastUpdatedAt = System.currentTimeMillis(),
                    )
                    saveSetup(context, current)

                    try {
                        ExtensionManager.install(context, remote, ExtensionReview.Mode.AUTO)
                        workingList[i] = item.copy(status = ItemStatus.INSTALLED, error = null)
                    } catch (c: CancellationException) {
                        workingList[i] = item.copy(status = ItemStatus.PENDING)
                        saveSetup(
                            context,
                            current.copy(inProgress = false, interrupted = true, currentExtension = null, items = workingList.toList()),
                        )
                        throw c
                    } catch (t: Throwable) {
                        workingList[i] = item.copy(status = ItemStatus.FAILED, error = OnlineErrors.friendly(t))
                    }

                    current = current.copy(
                        items = workingList.toList(),
                        lastUpdatedAt = System.currentTimeMillis(),
                    )
                    saveSetup(context, current)
                }

                OnlineRepository.clearCaches()
                runCatching { MySourcesStore.reconcileFromManagers(context.applicationContext) }
                val finished = current.copy(
                    inProgress = false,
                    interrupted = false,
                    currentExtension = null,
                    lastUpdatedAt = System.currentTimeMillis(),
                )
                saveSetup(context, finished)
                finished
            } finally {
                opMutex.unlock()
            }
        }

    private fun matchesLangAndNsfw(
        name: String,
        lang: String?,
        isNsfw: Boolean?,
        types: List<String> = emptyList(),
        filter: SetupFilter,
    ): Boolean {
        val safety = com.shintopc.cinova.developer.installer.SafetyClassifier.classify(
            com.shintopc.cinova.developer.installer.SafetyClassifier.ClassificationInput(
                name = name,
                nativeNsfw = isNsfw,
                tvTypesOrTypes = types,
            ),
        )
        if (!filter.includeNsfw && safety.classification != com.shintopc.cinova.developer.installer.SafetyClassification.SAFE) {
            return false
        }
        if (filter.languages.isNotEmpty()) {
            val norm = normalizeLanguage(lang)
            if (norm !in filter.languages) return false
        }
        return true
    }

    /**
     * One-click installs all missing extensions/plugins from currently installed/added
     * repositories, optionally filtered by [ecosystemFilter] and [filter].
     */
    suspend fun installAllFromInstalledRepos(
        context: Context,
        ecosystemFilter: SourceEcosystem? = null,
        filter: SetupFilter = SetupFilter(),
    ): RepoExtensionsInstallReport =
        withContext(Dispatchers.IO) {
            if (!DeveloperMode.isEnabled(context)) {
                return@withContext RepoExtensionsInstallReport(error = "Developer Mode is locked.")
            }
            if (!opMutex.tryLock()) {
                return@withContext _repoExtInstallReport.value
            }
            try {
                ExtensionManager.ensureLoaded(context)
                if (!Connectivity.isOnline(context)) {
                    val offline = RepoExtensionsInstallReport(
                        inProgress = false,
                        error = "No internet connection. Connect and try again.",
                    )
                    _repoExtInstallReport.value = offline
                    return@withContext offline
                }

                _repoExtInstallReport.value = RepoExtensionsInstallReport(
                    inProgress = true,
                    currentExtension = "Scanning installed repositories…",
                )

                val nsfwOnly = Profiles.currentContentMode() == Profiles.ContentMode.NSFW_ONLY
                val effectiveFilter = if (nsfwOnly) filter.copy(includeNsfw = true) else filter

                val csInstalled = ExtensionManager.state.value.installed.associateBy { it.key }
                val csPlugins = if (ecosystemFilter == null || ecosystemFilter == SourceEcosystem.CLOUDSTREAM) {
                    ExtensionManager.state.value.repos.flatMap { repo ->
                        runCatching { ExtensionSources.repoPlugins(repo.url, force = false).second }
                            .getOrDefault(emptyList())
                    }.distinctBy { it.key }.filter { ext ->
                        (nsfwOnly || (!ext.isNsfw && !AdultContent.hasAdultKeyword(ext.name))) &&
                            matchesFilter(ext, effectiveFilter)
                    }
                } else {
                    emptyList()
                }

                val targetHubEco = when (ecosystemFilter) {
                    SourceEcosystem.VEGA -> SourceHub.Ecosystem.VEGA
                    SourceEcosystem.NUVIO -> SourceHub.Ecosystem.NUVIO
                    SourceEcosystem.SKYSTREAM -> SourceHub.Ecosystem.SKYSTREAM
                    SourceEcosystem.HIKARI -> SourceHub.Ecosystem.HIKARI
                    SourceEcosystem.ZANGETSU -> SourceHub.Ecosystem.ZANGETSU
                    else -> null
                }
                val ecoInstalledKeys = EcosystemRegistry.state.value.installed.map { it.key }.toSet()
                val ecoPlugins = if (ecosystemFilter == null || targetHubEco != null) {
                    runCatching { EcosystemRegistry.available(context) }.getOrDefault(emptyList())
                        .filter { (repo, entry) ->
                            (targetHubEco == null || repo.ecosystem == targetHubEco) &&
                                matchesLangAndNsfw(entry.name, entry.lang, null, entry.types, effectiveFilter)
                        }
                } else {
                    emptyList()
                }

                val jsInstalledIds = JsSources.state.value.installed.map { it.id }.toSet()
                val jsPlugins = if (ecosystemFilter == null || ecosystemFilter == SourceEcosystem.MANGAYOMI) {
                    runCatching { JsSources.available(context) }.getOrDefault(emptyList())
                        .filter { entry ->
                            matchesLangAndNsfw(entry.name, entry.lang, entry.nsfw, listOf(entry.kindLabel), effectiveFilter)
                        }
                } else {
                    emptyList()
                }

                val tachiInstalledPkgs = TachiyomiExtensions.state.value.installed.map { it.pkg }.toSet()
                val tachiPlugins = buildList {
                    if (ecosystemFilter == null || ecosystemFilter == SourceEcosystem.ANIYOMI) {
                        addAll(runCatching { TachiyomiExtensions.available(context, TachiyomiExtensions.Kind.ANIME) }.getOrDefault(emptyList()))
                    }
                    if (ecosystemFilter == null || ecosystemFilter == SourceEcosystem.MIHON) {
                        addAll(runCatching { TachiyomiExtensions.available(context, TachiyomiExtensions.Kind.MANGA) }.getOrDefault(emptyList()))
                    }
                }.filter { item ->
                    matchesLangAndNsfw(item.displayName, item.entry.lang, item.entry.nsfw > 0, listOf(item.repo.kind.label), effectiveFilter)
                }

                val tasks = mutableListOf<Pair<String, suspend () -> Result<Unit>>>()
                var skipped = 0

                csPlugins.forEach { remote ->
                    when {
                        isCorrectlyInstalled(context, csInstalled[remote.key]) -> skipped++
                        remote.apiVersion > OnlineRuntime.API_VERSION -> skipped++
                        else -> tasks += remote.name to {
                            runCatching { ExtensionManager.install(context, remote, ExtensionReview.Mode.AUTO) }.map { }
                        }
                    }
                }
                ecoPlugins.forEach { (repo, entry) ->
                    val key = "${repo.ecosystem.name.lowercase()}:${repo.url}:${entry.id}"
                    val already = ecoInstalledKeys.any { it.endsWith(":${entry.id}") && it.startsWith("${repo.ecosystem.name.lowercase()}:") } ||
                        key in ecoInstalledKeys
                    if (already) skipped++ else tasks += entry.name to { EcosystemRegistry.install(context, repo, entry).map { } }
                }
                jsPlugins.forEach { entry ->
                    if (entry.id in jsInstalledIds) skipped++
                    else tasks += entry.name to { JsSources.install(context, entry) }
                }
                tachiPlugins.forEach { item ->
                    if (item.entry.pkg in tachiInstalledPkgs) skipped++
                    else tasks += item.displayName to { TachiyomiExtensions.install(context, item) }
                }

                var installed = 0
                var failed = 0
                var completed = 0
                val total = tasks.size
                _repoExtInstallReport.value = RepoExtensionsInstallReport(
                    inProgress = total > 0,
                    total = total,
                    skippedCount = skipped,
                )

                for ((name, action) in tasks) {
                    _repoExtInstallReport.update {
                        it.copy(currentExtension = name)
                    }
                    val res = try {
                        action()
                    } catch (c: CancellationException) {
                        _repoExtInstallReport.update {
                            it.copy(inProgress = false, currentExtension = null, error = "Cancelled")
                        }
                        throw c
                    } catch (t: Throwable) {
                        Result.failure(t)
                    }
                    if (res.isSuccess) installed++ else failed++
                    completed++
                    _repoExtInstallReport.value = RepoExtensionsInstallReport(
                        inProgress = completed < total,
                        currentExtension = if (completed < total) name else null,
                        total = total,
                        completed = completed,
                        installedCount = installed,
                        skippedCount = skipped,
                        failedCount = failed,
                    )
                }

                OnlineRepository.clearCaches()
                runCatching { MySourcesStore.reconcileFromManagers(context.applicationContext) }
                val finalReport = RepoExtensionsInstallReport(
                    inProgress = false,
                    currentExtension = null,
                    total = total,
                    completed = completed,
                    installedCount = installed,
                    skippedCount = skipped,
                    failedCount = failed,
                    timestamp = System.currentTimeMillis(),
                )
                _repoExtInstallReport.value = finalReport
                finalReport
            } finally {
                opMutex.unlock()
            }
        }

    /** Checks all eligible installed extensions for newer versions and updates only those needing updates. */
    suspend fun runUpdateAll(context: Context, keysFilter: Set<String>? = null): UpdateReport = withContext(Dispatchers.IO) {
        if (!DeveloperMode.isEnabled(context)) {
            return@withContext UpdateReport(error = "Developer Mode is locked.")
        }
        opMutex.withLock {
            ExtensionManager.ensureLoaded(context)
            _updateReport.update { it.copy(inProgress = true, error = null) }
            val available = runCatching {
                ExtensionSources.all(context.applicationContext, force = true, includeBuiltIn = true).items
            }.getOrElse { err ->
                val report = UpdateReport(inProgress = false, timestamp = System.currentTimeMillis(), error = OnlineErrors.friendly(err))
                _updateReport.value = report
                return@withContext report
            }

            val candidates = ExtensionManager.updatesFrom(available)
                .filter { (ext, _) -> keysFilter == null || ext.key in keysFilter }

            val results = mutableListOf<UpdateItemResult>()
            for ((ext, remote) in candidates) {
                _updateReport.update { it.copy(currentExtension = ext.name) }
                try {
                    // ExtensionManager.install preserves existing file & state until new bytes verify & load.
                    ExtensionManager.install(context, remote, ExtensionReview.Mode.AUTO)
                    results += UpdateItemResult(ext.key, ext.name, ext.version, remote.version, success = true)
                } catch (c: CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    results += UpdateItemResult(ext.key, ext.name, ext.version, remote.version, success = false, error = OnlineErrors.friendly(t))
                }
            }
            if (results.any { it.success }) OnlineRepository.clearCaches()
            val report = UpdateReport(
                inProgress = false,
                currentExtension = null,
                checkedCount = ExtensionManager.state.value.installed.size,
                results = results,
                timestamp = System.currentTimeMillis(),
            )
            _updateReport.value = report
            report
        }
    }

    /** Updates a single installed extension if a newer version is available. */
    suspend fun updateSingle(context: Context, ext: InstalledExtension): UpdateItemResult = withContext(Dispatchers.IO) {
        if (!DeveloperMode.isEnabled(context)) {
            return@withContext UpdateItemResult(ext.key, ext.name, ext.version, ext.version, false, "Developer Mode is locked.")
        }
        val available = runCatching {
            ExtensionSources.all(context.applicationContext, force = true, includeBuiltIn = true).items
        }.getOrElse { err ->
            return@withContext UpdateItemResult(ext.key, ext.name, ext.version, ext.version, false, OnlineErrors.friendly(err))
        }
        val remote = ExtensionManager.updatesFrom(available).firstOrNull { it.first.key == ext.key }?.second
            ?: return@withContext UpdateItemResult(ext.key, ext.name, ext.version, ext.version, true, "Already up to date")
        return@withContext runCatching {
            ExtensionManager.install(context, remote, ExtensionReview.Mode.AUTO)
            OnlineRepository.clearCaches()
            UpdateItemResult(ext.key, ext.name, ext.version, remote.version, true)
        }.getOrElse { err ->
            UpdateItemResult(ext.key, ext.name, ext.version, remote.version, false, OnlineErrors.friendly(err))
        }
    }

    /**
     * Repair Setup: inspects installed extensions, identifies missing files or failed loads,
     * checks repository availability, retries recoverable failures, and never deletes healthy extensions.
     */
    suspend fun runRepairSetup(context: Context): RepairReport = withContext(Dispatchers.IO) {
        if (!DeveloperMode.isEnabled(context)) {
            return@withContext RepairReport(error = "Developer Mode is locked.")
        }
        opMutex.withLock {
            _repairReport.update { it.copy(inProgress = true, error = null) }
            ExtensionManager.ensureLoaded(context)

            val entries = mutableListOf<RepairEntry>()
            val snap = ExtensionManager.state.value
            val missingKeys = ExtensionManager.missingFiles(context).map { it.key }.toSet()
            var healthy = 0

            // 1. Check installed extensions (never delete healthy ones).
            for (ext in snap.installed) {
                val isMissing = ext.key in missingKeys
                val info = snap.info(ext.key)
                val hasLoadError = ext.enabled && (!info.loaded || info.error != null)

                if (!isMissing && !hasLoadError) {
                    healthy++
                    continue
                }

                if (isMissing) {
                    if (ext.sourceUrl.startsWith("http")) {
                        val recovered = runCatching {
                            ExtensionManager.repairMissing(context)
                            ExtensionManager.state.value.installed.any {
                                it.key == ext.key && isCorrectlyInstalled(context, it)
                            }
                        }.getOrDefault(false)
                        entries += RepairEntry(
                            key = ext.key,
                            name = ext.name,
                            issue = "Missing plugin file",
                            repaired = recovered,
                            detail = if (recovered) "Re-downloaded and verified plugin file" else "Could not re-download plugin file",
                        )
                    } else {
                        entries += RepairEntry(
                            key = ext.key,
                            name = ext.name,
                            issue = "Missing local plugin file",
                            repaired = false,
                            detail = "Manual local file missing; reinstall from source",
                        )
                    }
                } else if (hasLoadError) {
                    // Retry loading by toggling enabled state cleanly.
                    val recovered = runCatching {
                        ExtensionManager.setEnabled(context, ext.key, false)
                        ExtensionManager.setEnabled(context, ext.key, true)
                        val after = ExtensionManager.state.value.info(ext.key)
                        after.loaded && after.error == null
                    }.getOrDefault(false)
                    entries += RepairEntry(
                        key = ext.key,
                        name = ext.name,
                        issue = info.error ?: "Failed to load",
                        repaired = recovered,
                        detail = if (recovered) "Reloaded extension successfully" else (ExtensionManager.state.value.info(ext.key).error ?: "Reload failed"),
                    )
                }
            }

            // 2. Check built-in repository availability.
            val repos = _repos.value.ifEmpty {
                loadBuiltInCatalog(context, force = false)
                _repos.value
            }
            var repoOk = 0
            var repoFail = 0
            val updatedRepos = repos.map { repo ->
                val check = checkRepoAvailability(repo)
                if (check.available == true) repoOk++ else repoFail++
                check
            }
            _repos.value = updatedRepos

            val repairedCount = entries.count { it.repaired }
            val report = RepairReport(
                inProgress = false,
                healthyCount = healthy,
                issuesFound = entries.size,
                repairedCount = repairedCount,
                unrecoveredCount = entries.size - repairedCount,
                repoChecksOk = repoOk,
                repoChecksFailed = repoFail,
                entries = entries,
                timestamp = System.currentTimeMillis(),
            )
            _repairReport.value = report
            report
        }
    }

    /** Syncs all built-in repositories or only those that previously failed. */
    suspend fun syncBuiltInRepos(context: Context, failedOnly: Boolean = false): List<RepoStatus> =
        withContext(Dispatchers.IO) {
            if (!DeveloperMode.isEnabled(context)) return@withContext emptyList()
            if (_repos.value.isEmpty()) loadBuiltInCatalog(context, force = true)
            val current = _repos.value
            val updated = current.map { repo ->
                if (failedOnly && repo.available == true && repo.error == null) {
                    repo
                } else {
                    _repos.update { list -> list.map { if (it.url == repo.url) it.copy(syncing = true) else it } }
                    checkRepoAvailability(repo)
                }
            }
            _repos.value = updated
            updated
        }

    private suspend fun checkRepoAvailability(repo: RepoStatus): RepoStatus {
        val now = System.currentTimeMillis()
        return if (repo.ecosystem == SourceEcosystem.CLOUDSTREAM) {
            runCatching { ExtensionSources.repoPlugins(repo.url, force = true) }.fold(
                onSuccess = { (_, items) ->
                    repo.copy(
                        extensionCount = items.size,
                        available = true,
                        syncing = false,
                        lastCheckedAt = now,
                        error = null,
                    )
                },
                onFailure = { err ->
                    repo.copy(
                        available = false,
                        syncing = false,
                        lastCheckedAt = now,
                        error = OnlineErrors.friendly(err),
                    )
                },
            )
        } else {
            runCatching {
                val req = okhttp3.Request.Builder().url(repo.url).get().build()
                com.shintopc.cinova.network.NetworkClient.get().newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                }
            }.fold(
                onSuccess = {
                    repo.copy(available = true, syncing = false, lastCheckedAt = now, error = null)
                },
                onFailure = { err ->
                    repo.copy(available = false, syncing = false, lastCheckedAt = now, error = OnlineErrors.friendly(err))
                },
            )
        }
    }

    internal fun isCorrectlyInstalled(context: Context, ext: InstalledExtension?): Boolean {
        if (ext == null || ext.fileName.isBlank()) return false
        val file = ExtensionManager.pluginFile(context, ext)
        return file.isFile && file.length() > 0L
    }

    private fun normalizeUrl(url: String): String = url.trim().trimEnd('/').lowercase()

    internal fun encodeSetup(p: SetupProgress): String = JSONObject().apply {
        put("profileId", p.profileId)
        put("inProgress", p.inProgress)
        put("interrupted", p.interrupted)
        put("lastUpdatedAt", p.lastUpdatedAt)
        put("summaryError", p.summaryError)
        put(
            "items",
            JSONArray().apply {
                p.items.forEach { item ->
                    put(
                        JSONObject().apply {
                            put("key", item.key)
                            put("name", item.name)
                            put("repoUrl", item.repoUrl)
                            put("repoName", item.repoName)
                            put("version", item.version)
                            put("apiVersion", item.apiVersion)
                            put("status", item.status.name)
                            put("error", item.error)
                        },
                    )
                }
            },
        )
    }.toString()

    internal fun decodeSetup(text: String, expectedProfileId: String): SetupProgress {
        val o = JSONObject(text)
        val arr = o.optJSONArray("items") ?: JSONArray()
        val items = (0 until arr.length()).mapNotNull { i ->
            val x = arr.optJSONObject(i) ?: return@mapNotNull null
            val status = runCatching { ItemStatus.valueOf(x.optString("status")) }.getOrDefault(ItemStatus.PENDING)
            SetupItem(
                key = x.optString("key"),
                name = x.optString("name"),
                repoUrl = x.optString("repoUrl"),
                repoName = x.optString("repoName"),
                version = x.optInt("version"),
                apiVersion = x.optInt("apiVersion", 1),
                status = status,
                error = x.optString("error").takeIf { it.isNotBlank() && it != "null" },
            )
        }
        return SetupProgress(
            profileId = o.optString("profileId").ifBlank { expectedProfileId },
            inProgress = o.optBoolean("inProgress", false),
            interrupted = o.optBoolean("interrupted", false),
            items = items,
            lastUpdatedAt = o.optLong("lastUpdatedAt", 0L),
            summaryError = o.optString("summaryError").takeIf { it.isNotBlank() && it != "null" },
        )
    }
}
