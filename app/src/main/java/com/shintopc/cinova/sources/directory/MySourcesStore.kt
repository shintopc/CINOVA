/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.sources.directory

import android.content.Context
import com.shintopc.cinova.data.SafeJsonFile
import com.shintopc.cinova.online.ExtensionManager
import com.shintopc.cinova.sources.ecosystem.EcosystemRegistry
import com.shintopc.cinova.sources.js.JsSources
import com.shintopc.cinova.sources.stremio.StremioAddons
import com.shintopc.cinova.sources.tachiyomi.TachiyomiExtensions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File

/**
 * Persistence & synchronization store for **Settings → My Sources**.
 *
 * Tracks added repositories across all supported ecosystems, enables/disables them,
 * syncs/retries individual or all repositories, and reconciles repos added through
 * legacy/direct screens so everything stays in one place.
 */
object MySourcesStore {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val mutex = Mutex()
    private val lock = Any()
    @Volatile private var loaded = false

    private val _sources = MutableStateFlow<List<AddedSourceRecord>>(emptyList())
    val sources: StateFlow<List<AddedSourceRecord>> = _sources.asStateFlow()

    private val _syncingUrls = MutableStateFlow<Set<String>>(emptySet())
    val syncingUrls: StateFlow<Set<String>> = _syncingUrls.asStateFlow()

    private fun storeFile(context: Context): File =
        File(File(context.filesDir, "sources").apply { mkdirs() }, "my_sources.json")

    fun start(context: Context) {
        ensureLoaded(context.applicationContext)
    }

    private fun ensureLoaded(context: Context) = synchronized(lock) {
        if (loaded) return@synchronized
        val saved = SafeJsonFile.read(storeFile(context)) { decode(it) }.value.orEmpty()
        _sources.value = saved.distinctBy { normalizeKey(it.url) }
        loaded = true
    }

    private fun updateAndSave(context: Context, transform: (List<AddedSourceRecord>) -> List<AddedSourceRecord>) = synchronized(lock) {
        ensureLoaded(context)
        val next = transform(_sources.value).distinctBy { normalizeKey(it.url) }
        _sources.value = next
        SafeJsonFile.write(storeFile(context), encode(next))
    }

    /** Reconciles repositories already stored in underlying ecosystem managers. */
    suspend fun reconcileFromManagers(context: Context) = withContext(Dispatchers.IO) {
        ensureLoaded(context)
        val existing = _sources.value.associateBy { normalizeKey(it.url) }.toMutableMap()
        val now = System.currentTimeMillis()
        var changed = false

        ExtensionManager.state.value.repos.forEach { r ->
            val key = normalizeKey(r.url)
            if (key !in existing) {
                existing[key] = AddedSourceRecord(
                    url = r.url,
                    name = r.name,
                    ecosystem = SourceEcosystem.CLOUDSTREAM,
                    enabled = r.enabled,
                    addedAt = r.addedAt.takeIf { it > 0 } ?: now,
                    lastSyncedAt = r.addedAt.takeIf { it > 0 } ?: now,
                    isThirdParty = true,
                    compatibility = Compatibility.SUPPORTED,
                )
                changed = true
            }
        }
        ExtensionManager.state.value.installed
            .groupBy { normalizeKey(it.repoUrl) }
            .forEach { (key, exts) ->
                if (key.isNotBlank() && key !in existing) {
                    val first = exts.first()
                    existing[key] = AddedSourceRecord(
                        url = first.repoUrl,
                        name = first.repoName.ifBlank { first.repoUrl },
                        ecosystem = SourceEcosystem.CLOUDSTREAM,
                        enabled = exts.any { it.enabled },
                        addedAt = first.installedAt.takeIf { it > 0 } ?: now,
                        lastSyncedAt = first.installedAt.takeIf { it > 0 } ?: now,
                        addonCount = exts.size,
                        isThirdParty = true,
                        compatibility = Compatibility.SUPPORTED,
                    )
                    changed = true
                }
            }
        EcosystemRegistry.state.value.repos.forEach { r ->
            val key = normalizeKey(r.url)
            if (key !in existing) {
                val eco = SourceEcosystem.fromKey(r.ecosystem.name)
                existing[key] = AddedSourceRecord(
                    url = r.url,
                    name = r.name,
                    ecosystem = eco,
                    enabled = true,
                    addedAt = r.addedAt.takeIf { it > 0 } ?: now,
                    lastSyncedAt = r.addedAt.takeIf { it > 0 } ?: now,
                    isThirdParty = true,
                    compatibility = eco.defaultCompatibility,
                )
                changed = true
            }
        }
        StremioAddons.addons.value.forEach { a ->
            val key = normalizeKey(a.manifestUrl)
            if (key !in existing) {
                existing[key] = AddedSourceRecord(
                    url = a.manifestUrl,
                    name = a.name,
                    ecosystem = SourceEcosystem.STREMIO,
                    enabled = true,
                    addedAt = now,
                    lastSyncedAt = now,
                    addonCount = 1,
                    isThirdParty = !a.manifestUrl.contains("cinemeta.strem.io", ignoreCase = true),
                    compatibility = Compatibility.SUPPORTED,
                    addons = listOf(AddonSummary(a.id, a.name, a.version, a.description, a.types)),
                )
                changed = true
            }
        }
        TachiyomiExtensions.state.value.repos.forEach { r ->
            val key = normalizeKey(r.url)
            if (key !in existing) {
                val eco = if (r.kind == TachiyomiExtensions.Kind.ANIME) SourceEcosystem.ANIYOMI else SourceEcosystem.MIHON
                existing[key] = AddedSourceRecord(
                    url = r.url,
                    name = r.name.ifBlank { eco.label },
                    ecosystem = eco,
                    enabled = true,
                    addedAt = now,
                    lastSyncedAt = now,
                    isThirdParty = true,
                    compatibility = Compatibility.SUPPORTED,
                )
                changed = true
            }
        }
        JsSources.state.value.repos.forEach { url ->
            val key = normalizeKey(url)
            if (key !in existing) {
                existing[key] = AddedSourceRecord(
                    url = url,
                    name = url.substringBeforeLast('/').substringAfterLast('/').ifBlank { "Mangayomi JS" },
                    ecosystem = SourceEcosystem.MANGAYOMI,
                    enabled = true,
                    addedAt = now,
                    lastSyncedAt = now,
                    isThirdParty = true,
                    compatibility = Compatibility.SUPPORTED,
                )
                changed = true
            }
        }
        if (changed) {
            updateAndSave(context) { existing.values.toList() }
        }
    }

    /**
     * One-click Add Source pipeline:
     * 1. Validate URL (HTTPS, no private/local SSRF)
     * 2. Inspect manifest & verify structure
     * 3. Check compatibility with CINOVA
     * 4. Register via ecosystem adapter
     * 5. Persist in MySourcesStore
     */
    suspend fun addSource(
        context: Context,
        rawUrl: String,
        directoryRepo: DirectoryRepo? = null,
    ): Result<AddedSourceRecord> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                when (val v = SourceUrlSecurity.validateRepoUrl(rawUrl)) {
                    is SourceUrlSecurity.ValidationResult.Invalid -> error(v.reason)
                    is SourceUrlSecurity.ValidationResult.Valid -> Unit
                }
                val inspection = SourceAdapterRegistry.inspectRemote(rawUrl)
                if (inspection.ecosystem == SourceEcosystem.UNSUPPORTED ||
                    inspection.compatibility == Compatibility.UNSUPPORTED
                ) {
                    error(inspection.compatibilityNote ?: "This repository format is not supported by CINOVA.")
                }
                val adapter = SourceAdapterRegistry.adapterFor(inspection.ecosystem)
                    ?: error("No compatible adapter available for ${inspection.ecosystem.label}.")

                val sync = adapter.addAndSync(
                    context,
                    inspection.resolvedUrl,
                    fallbackName = directoryRepo?.name ?: inspection.name,
                )
                val now = System.currentTimeMillis()
                val record = AddedSourceRecord(
                    url = sync.resolvedUrl,
                    name = directoryRepo?.name?.ifBlank { null } ?: sync.name,
                    ecosystem = sync.ecosystem,
                    enabled = true,
                    addedAt = now,
                    lastSyncedAt = now,
                    lastSyncError = null,
                    addonCount = sync.addons.size.takeIf { it > 0 } ?: directoryRepo?.addonCount,
                    isThirdParty = directoryRepo?.isThirdParty ?: true,
                    compatibility = sync.compatibility,
                    compatibilityNote = sync.compatibilityNote ?: directoryRepo?.compatibilityNote,
                    addons = sync.addons.ifEmpty { inspection.addons },
                )
                updateAndSave(context) { list ->
                    list.filterNot { normalizeKey(it.url) == normalizeKey(record.url) || normalizeKey(it.url) == normalizeKey(rawUrl) } + record
                }
                record
            }
        }
    }

    suspend fun syncSource(context: Context, url: String): Result<AddedSourceRecord> = withContext(Dispatchers.IO) {
        val current = _sources.value.firstOrNull { normalizeKey(it.url) == normalizeKey(url) }
            ?: return@withContext Result.failure(IllegalStateException("Repository not found."))
        if (!current.enabled) {
            return@withContext Result.failure(IllegalStateException("Repository is disabled."))
        }
        _syncingUrls.value = _syncingUrls.value + current.url
        return@withContext try {
            val adapter = SourceAdapterRegistry.adapterFor(current.ecosystem)
                ?: error("No adapter for ${current.ecosystem.label}.")
            val sync = adapter.sync(context, current.url, current.name)
            val now = System.currentTimeMillis()
            val updated = current.copy(
                name = sync.name.ifBlank { current.name },
                lastSyncedAt = now,
                lastSyncError = null,
                addonCount = sync.addons.size.takeIf { it > 0 } ?: current.addonCount,
                compatibility = sync.compatibility,
                compatibilityNote = sync.compatibilityNote,
                addons = sync.addons.ifEmpty { current.addons },
            )
            updateAndSave(context) { list -> list.map { if (normalizeKey(it.url) == normalizeKey(url)) updated else it } }
            Result.success(updated)
        } catch (t: Throwable) {
            val failed = current.copy(lastSyncError = t.message ?: "Sync failed")
            updateAndSave(context) { list -> list.map { if (normalizeKey(it.url) == normalizeKey(url)) failed else it } }
            Result.failure(t)
        } finally {
            _syncingUrls.value = _syncingUrls.value - current.url
        }
    }

    suspend fun syncAll(context: Context): Pair<Int, Int> = withContext(Dispatchers.IO) {
        var ok = 0
        var fail = 0
        val enabledRepos = _sources.value.filter { it.enabled }
        for (repo in enabledRepos) {
            syncSource(context, repo.url).onSuccess { ok++ }.onFailure { fail++ }
        }
        ok to fail
    }

    suspend fun setEnabled(context: Context, url: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        val current = _sources.value.firstOrNull { normalizeKey(it.url) == normalizeKey(url) } ?: return@withContext
        when (current.ecosystem) {
            SourceEcosystem.CLOUDSTREAM -> {
                com.shintopc.cinova.online.ExtensionManager.setRepositoryEnabled(context, current.url, enabled)
            }
            SourceEcosystem.VEGA, SourceEcosystem.NUVIO, SourceEcosystem.SKYSTREAM, SourceEcosystem.HIKARI, SourceEcosystem.ZANGETSU -> {
                com.shintopc.cinova.sources.ecosystem.EcosystemRegistry.setRepoEnabled(context, current.url, enabled)
            }
            else -> {
                val adapter = SourceAdapterRegistry.adapterFor(current.ecosystem)
                if (enabled) {
                    runCatching { adapter?.addAndSync(context, current.url, current.name) }
                } else {
                    runCatching { adapter?.remove(context, current.url) }
                }
            }
        }
        runCatching { com.shintopc.cinova.online.OnlineRepository.clearCaches() }
        updateAndSave(context) { list ->
            list.map { if (normalizeKey(it.url) == normalizeKey(url)) it.copy(enabled = enabled) else it }
        }
    }

    /** One-click enable or disable for every repository and extension in [ecosystem]. */
    suspend fun setEcosystemEnabled(context: Context, ecosystem: SourceEcosystem, enabled: Boolean) = withContext(Dispatchers.IO) {
        when (ecosystem) {
            SourceEcosystem.CLOUDSTREAM -> com.shintopc.cinova.online.ExtensionManager.setAllEnabled(context, enabled)
            SourceEcosystem.VEGA -> com.shintopc.cinova.sources.ecosystem.EcosystemRegistry.setEcosystemEnabled(context, com.shintopc.cinova.sources.SourceHub.Ecosystem.VEGA, enabled)
            SourceEcosystem.NUVIO -> com.shintopc.cinova.sources.ecosystem.EcosystemRegistry.setEcosystemEnabled(context, com.shintopc.cinova.sources.SourceHub.Ecosystem.NUVIO, enabled)
            SourceEcosystem.SKYSTREAM -> com.shintopc.cinova.sources.ecosystem.EcosystemRegistry.setEcosystemEnabled(context, com.shintopc.cinova.sources.SourceHub.Ecosystem.SKYSTREAM, enabled)
            SourceEcosystem.HIKARI -> com.shintopc.cinova.sources.ecosystem.EcosystemRegistry.setEcosystemEnabled(context, com.shintopc.cinova.sources.SourceHub.Ecosystem.HIKARI, enabled)
            SourceEcosystem.ZANGETSU -> com.shintopc.cinova.sources.ecosystem.EcosystemRegistry.setEcosystemEnabled(context, com.shintopc.cinova.sources.SourceHub.Ecosystem.ZANGETSU, enabled)
            SourceEcosystem.MANGAYOMI -> com.shintopc.cinova.sources.js.JsSources.setAllEnabled(context, enabled)
            SourceEcosystem.STREMIO -> com.shintopc.cinova.sources.stremio.StremioAddons.setAllEnabled(context, enabled)
            else -> {
                val adapter = SourceAdapterRegistry.adapterFor(ecosystem)
                _sources.value.filter { it.ecosystem == ecosystem }.forEach { rec ->
                    if (enabled) runCatching { adapter?.addAndSync(context, rec.url, rec.name) }
                    else runCatching { adapter?.remove(context, rec.url) }
                }
            }
        }
        runCatching { com.shintopc.cinova.online.OnlineRepository.clearCaches() }
        updateAndSave(context) { list ->
            list.map { if (it.ecosystem == ecosystem) it.copy(enabled = enabled) else it }
        }
    }

    suspend fun removeSource(context: Context, url: String) = withContext(Dispatchers.IO) {
        val current = _sources.value.firstOrNull { normalizeKey(it.url) == normalizeKey(url) }
        if (current != null) {
            runCatching { SourceAdapterRegistry.adapterFor(current.ecosystem)?.remove(context, current.url) }
        }
        updateAndSave(context) { list -> list.filterNot { normalizeKey(it.url) == normalizeKey(url) } }
    }

    fun isAdded(url: String): Boolean = _sources.value.any { normalizeKey(it.url) == normalizeKey(url) }

    internal fun normalizeKey(url: String): String = url.trim().trimEnd('/').lowercase()

    internal fun encode(list: List<AddedSourceRecord>): String = buildJsonArray {
        list.forEach { r ->
            add(buildJsonObject {
                put("url", r.url)
                put("name", r.name)
                put("ecosystem", r.ecosystem.name)
                put("enabled", r.enabled)
                put("addedAt", r.addedAt)
                put("lastSyncedAt", r.lastSyncedAt)
                r.lastSyncError?.let { put("lastSyncError", it) }
                r.addonCount?.let { put("addonCount", it) }
                put("isThirdParty", r.isThirdParty)
                put("compatibility", r.compatibility.name)
                r.compatibilityNote?.let { put("compatibilityNote", it) }
                put("addons", buildJsonArray {
                    r.addons.forEach { a ->
                        add(buildJsonObject {
                            put("id", a.id)
                            put("name", a.name)
                            put("version", a.version)
                            put("description", a.description)
                            put("types", buildJsonArray { a.types.forEach { add(JsonPrimitive(it)) } })
                        })
                    }
                })
            })
        }
    }.toString()

    internal fun decode(text: String): List<AddedSourceRecord> {
        val arr = json.parseToJsonElement(text) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val url = (o["url"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val name = (o["name"] as? JsonPrimitive)?.contentOrNull ?: url
            val eco = SourceEcosystem.fromKey((o["ecosystem"] as? JsonPrimitive)?.contentOrNull)
            val compat = runCatching {
                Compatibility.valueOf((o["compatibility"] as? JsonPrimitive)?.contentOrNull ?: "")
            }.getOrDefault(eco.defaultCompatibility)
            val addons = (o["addons"] as? JsonArray).orEmpty().mapNotNull { ae ->
                val ao = ae as? JsonObject ?: return@mapNotNull null
                val id = (ao["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val aname = (ao["name"] as? JsonPrimitive)?.contentOrNull ?: id
                AddonSummary(
                    id = id,
                    name = aname,
                    version = (ao["version"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                    description = (ao["description"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                    types = (ao["types"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
                )
            }
            AddedSourceRecord(
                url = url,
                name = name,
                ecosystem = eco,
                enabled = (o["enabled"] as? JsonPrimitive)?.booleanOrNull ?: true,
                addedAt = (o["addedAt"] as? JsonPrimitive)?.longOrNull ?: 0L,
                lastSyncedAt = (o["lastSyncedAt"] as? JsonPrimitive)?.longOrNull ?: 0L,
                lastSyncError = (o["lastSyncError"] as? JsonPrimitive)?.contentOrNull,
                addonCount = (o["addonCount"] as? JsonPrimitive)?.intOrNull,
                isThirdParty = (o["isThirdParty"] as? JsonPrimitive)?.booleanOrNull ?: true,
                compatibility = compat,
                compatibilityNote = (o["compatibilityNote"] as? JsonPrimitive)?.contentOrNull,
                addons = addons,
            )
        }
    }
}
