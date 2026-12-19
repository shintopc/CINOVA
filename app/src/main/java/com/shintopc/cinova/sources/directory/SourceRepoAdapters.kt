/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.sources.directory

import android.content.Context
import com.shintopc.cinova.FeatureFlags
import com.shintopc.cinova.online.ExtensionFormats
import com.shintopc.cinova.online.ExtensionManager
import com.shintopc.cinova.online.ExtensionSources
import com.shintopc.cinova.sources.SourceHub
import com.shintopc.cinova.sources.UniversalAdd
import com.shintopc.cinova.sources.ecosystem.EcosystemRegistry
import com.shintopc.cinova.sources.ecosystem.RepoFormats
import com.shintopc.cinova.sources.js.JsSources
import com.shintopc.cinova.sources.stremio.StremioAddons
import com.shintopc.cinova.sources.tachiyomi.TachiyomiExtensions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Modular adapter contract for each supported repository ecosystem.
 */
interface SourceRepoAdapter {
    val ecosystem: SourceEcosystem
    suspend fun addAndSync(context: Context, url: String, fallbackName: String? = null): SyncResult
    suspend fun sync(context: Context, url: String, fallbackName: String? = null): SyncResult
    suspend fun remove(context: Context, url: String)
}

data class SyncResult(
    val resolvedUrl: String,
    val name: String,
    val ecosystem: SourceEcosystem,
    val compatibility: Compatibility,
    val compatibilityNote: String?,
    val addons: List<AddonSummary>,
)

data class InspectionResult(
    val resolvedUrl: String,
    val name: String,
    val ecosystem: SourceEcosystem,
    val compatibility: Compatibility,
    val compatibilityNote: String?,
    val addons: List<AddonSummary>,
)

object SourceAdapterRegistry {
    private val adapters: Map<SourceEcosystem, SourceRepoAdapter> = listOf(
        CloudStreamRepoAdapter,
        StremioAddonRepoAdapter,
        EcosystemScriptRepoAdapter(SourceEcosystem.VEGA, SourceHub.Ecosystem.VEGA),
        EcosystemScriptRepoAdapter(SourceEcosystem.NUVIO, SourceHub.Ecosystem.NUVIO),
        EcosystemScriptRepoAdapter(SourceEcosystem.SKYSTREAM, SourceHub.Ecosystem.SKYSTREAM),
        EcosystemScriptRepoAdapter(SourceEcosystem.HIKARI, SourceHub.Ecosystem.HIKARI),
        EcosystemScriptRepoAdapter(SourceEcosystem.ZANGETSU, SourceHub.Ecosystem.ZANGETSU),
        TachiyomiRepoAdapter(SourceEcosystem.ANIYOMI, TachiyomiExtensions.Kind.ANIME),
        TachiyomiRepoAdapter(SourceEcosystem.MIHON, TachiyomiExtensions.Kind.MANGA),
        MangayomiRepoAdapter,
    ).associateBy { it.ecosystem }

    fun adapterFor(ecosystem: SourceEcosystem): SourceRepoAdapter? = adapters[ecosystem]

    /**
     * Pure format + compatibility classifier for downloaded manifest text.
     * Does not execute any code or install anything.
     */
    fun classifyManifest(url: String, text: String): InspectionResult {
        val bytes = text.toByteArray()
        val kind = UniversalAdd.sniff(url, bytes)
        val parsed = RepoFormats.parse(text, url)
        return when {
            kind == UniversalAdd.Kind.CS_REPO || kind == UniversalAdd.Kind.CS_LIST ||
                parsed?.ecosystem == SourceHub.Ecosystem.CLOUDSTREAM -> {
                val repo = runCatching { ExtensionFormats.parseRepo(url, text) }.getOrNull()
                val plugins = runCatching {
                    if (repo != null && repo.pluginLists == listOf(url)) {
                        ExtensionFormats.parsePlugins(url, text, repo)
                    } else {
                        emptyList()
                    }
                }.getOrDefault(emptyList())
                val count = if (plugins.isNotEmpty()) plugins.size else repo?.pluginLists?.size ?: 0
                InspectionResult(
                    resolvedUrl = url,
                    name = repo?.name ?: parsed?.name ?: ExtensionFormats.repoNameFromUrl(url),
                    ecosystem = SourceEcosystem.CLOUDSTREAM,
                    compatibility = Compatibility.SUPPORTED,
                    compatibilityNote = if (plugins.isNotEmpty()) {
                        "CloudStream plugin list ($count extension${if (count == 1) "" else "s"})."
                    } else {
                        "CloudStream repository ($count plugin list${if (count == 1) "" else "s"})."
                    },
                    addons = plugins.map { AddonSummary(it.internalName, it.name, it.version.toString(), it.description.orEmpty()) },
                )
            }
            kind == UniversalAdd.Kind.STREMIO -> {
                val obj = runCatching { RepoFormats.json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                val name = (obj?.get("name") as? JsonPrimitive)?.contentOrNull ?: "Stremio addon"
                val id = (obj?.get("id") as? JsonPrimitive)?.contentOrNull ?: url
                val ver = (obj?.get("version") as? JsonPrimitive)?.contentOrNull.orEmpty()
                val desc = (obj?.get("description") as? JsonPrimitive)?.contentOrNull.orEmpty()
                val types = (obj?.get("types") as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    .orEmpty()
                InspectionResult(
                    resolvedUrl = url,
                    name = name,
                    ecosystem = SourceEcosystem.STREMIO,
                    compatibility = Compatibility.SUPPORTED,
                    compatibilityNote = "Stremio addon manifest verified.",
                    addons = listOf(AddonSummary(id = id, name = name, version = ver, description = desc, types = types)),
                )
            }
            parsed?.ecosystem == SourceHub.Ecosystem.VEGA || kind == UniversalAdd.Kind.VEGA_REPO -> {
                val ok = FeatureFlags.isOn(FeatureFlags.Flag.SCRIPTS_VEGA)
                InspectionResult(
                    resolvedUrl = url,
                    name = parsed?.name ?: "Vega repository",
                    ecosystem = SourceEcosystem.VEGA,
                    compatibility = if (ok) Compatibility.SUPPORTED else Compatibility.UNSUPPORTED,
                    compatibilityNote = if (ok) "Runs in CINOVA's sandboxed JavaScript engine." else "Vega script runtime is disabled.",
                    addons = parsed?.plugins?.map { AddonSummary(it.id, it.name, it.version, types = it.types) }.orEmpty(),
                )
            }
            parsed?.ecosystem == SourceHub.Ecosystem.NUVIO || kind == UniversalAdd.Kind.NUVIO_REPO -> {
                val ok = FeatureFlags.isOn(FeatureFlags.Flag.SCRIPTS_NUVIO)
                InspectionResult(
                    resolvedUrl = url,
                    name = parsed?.name ?: "Nuvio scrapers",
                    ecosystem = SourceEcosystem.NUVIO,
                    compatibility = if (ok) Compatibility.SUPPORTED else Compatibility.UNSUPPORTED,
                    compatibilityNote = if (ok) "Stream-only scrapers (adds extra streams during playback)." else "Nuvio runtime is disabled.",
                    addons = parsed?.plugins?.map { AddonSummary(it.id, it.name, it.version, types = it.types) }.orEmpty(),
                )
            }
            parsed?.ecosystem == SourceHub.Ecosystem.SKYSTREAM || kind == UniversalAdd.Kind.SKYSTREAM_REPO -> {
                val ok = FeatureFlags.isOn(FeatureFlags.Flag.SCRIPTS_SKYSTREAM)
                InspectionResult(
                    resolvedUrl = url,
                    name = parsed?.name ?: "SkyStream repository",
                    ecosystem = SourceEcosystem.SKYSTREAM,
                    compatibility = if (ok) Compatibility.SUPPORTED else Compatibility.UNSUPPORTED,
                    compatibilityNote = if (ok) "Runs via CINOVA's SkyStream runtime adapter." else "SkyStream adapter is disabled.",
                    addons = parsed?.plugins?.map { AddonSummary(it.id, it.name, it.version, types = it.types) }.orEmpty(),
                )
            }
            parsed?.ecosystem == SourceHub.Ecosystem.HIKARI -> {
                val ok = FeatureFlags.isOn(FeatureFlags.Flag.SCRIPTS_HIKARI)
                InspectionResult(
                    resolvedUrl = url,
                    name = parsed.name,
                    ecosystem = SourceEcosystem.HIKARI,
                    compatibility = if (ok) Compatibility.SUPPORTED else Compatibility.UNSUPPORTED,
                    compatibilityNote = if (ok) "Runs via CINOVA's Hikari .hiki runtime bridge." else "Hikari runtime is disabled.",
                    addons = parsed.plugins.map { AddonSummary(it.id, it.name, it.version, types = it.types) },
                )
            }
            parsed?.ecosystem == SourceHub.Ecosystem.ZANGETSU -> {
                val ok = FeatureFlags.isOn(FeatureFlags.Flag.SCRIPTS_ZANGETSU)
                InspectionResult(
                    resolvedUrl = url,
                    name = parsed.name,
                    ecosystem = SourceEcosystem.ZANGETSU,
                    compatibility = if (ok) Compatibility.SUPPORTED else Compatibility.UNSUPPORTED,
                    compatibilityNote = if (ok) "Runs in CINOVA's sandboxed Zangetsu JavaScript engine." else "Zangetsu runtime is disabled.",
                    addons = parsed.plugins.map { AddonSummary(it.id, it.name, it.version, types = it.types) },
                )
            }
            kind == UniversalAdd.Kind.ANIYOMI_REPO -> InspectionResult(
                resolvedUrl = url,
                name = url.substringBeforeLast('/').substringAfterLast('/').ifBlank { "Aniyomi repository" },
                ecosystem = SourceEcosystem.ANIYOMI,
                compatibility = Compatibility.SUPPORTED,
                compatibilityNote = "Aniyomi anime extension repository.",
                addons = emptyList(),
            )
            kind == UniversalAdd.Kind.MIHON_REPO || kind == UniversalAdd.Kind.TACHI_REPO -> InspectionResult(
                resolvedUrl = url,
                name = url.substringBeforeLast('/').substringAfterLast('/').ifBlank { "Mihon repository" },
                ecosystem = SourceEcosystem.MIHON,
                compatibility = Compatibility.SUPPORTED,
                compatibilityNote = "Mihon manga extension repository.",
                addons = emptyList(),
            )
            kind == UniversalAdd.Kind.JS_REPO -> InspectionResult(
                resolvedUrl = url,
                name = url.substringBeforeLast('/').substringAfterLast('/').ifBlank { "Mangayomi JS repository" },
                ecosystem = SourceEcosystem.MANGAYOMI,
                compatibility = Compatibility.SUPPORTED,
                compatibilityNote = "Mangayomi JavaScript extension repository.",
                addons = emptyList(),
            )
            else -> InspectionResult(
                resolvedUrl = url,
                name = url.substringAfterLast('/').ifBlank { "Unknown repository" },
                ecosystem = SourceEcosystem.UNSUPPORTED,
                compatibility = Compatibility.UNSUPPORTED,
                compatibilityNote = "Unrecognized or unsupported repository manifest format.",
                addons = emptyList(),
            )
        }
    }

    /**
     * Fetches and validates a repository URL (trying candidate manifest files for GitHub/root URLs).
     */
    suspend fun inspectRemote(rawUrl: String): InspectionResult = withContext(Dispatchers.IO) {
        val candidates = UniversalAdd.candidates(rawUrl)
        var lastError: Throwable? = null
        for (candidate in candidates) {
            if (SourceUrlSecurity.validateRepoUrl(candidate) !is SourceUrlSecurity.ValidationResult.Valid) continue
            val text = runCatching { SourceUrlSecurity.fetchValidatedText(candidate) }
                .onFailure { lastError = it }
                .getOrNull() ?: continue
            val result = classifyManifest(candidate, text)
            if (result.ecosystem != SourceEcosystem.UNSUPPORTED) return@withContext result
        }
        throw lastError ?: IllegalArgumentException("Could not find a supported repository manifest at that URL.")
    }
}

internal fun isAllowedRepoLanguage(lang: String?): Boolean {
    val l = lang?.trim()?.lowercase()
    return l.isNullOrBlank() || l in setOf("en", "ta", "ml", "hi", "english", "tamil", "malayalam", "hindi", "all", "multi")
}

object CloudStreamRepoAdapter : SourceRepoAdapter {
    override val ecosystem = SourceEcosystem.CLOUDSTREAM

    override suspend fun addAndSync(context: Context, url: String, fallbackName: String?): SyncResult {
        val repo = ExtensionManager.addRepository(context, url)
        val extensions = runCatching { ExtensionSources.all(context, force = true).items }.getOrDefault(emptyList())
            .filter { it.repoUrl.equals(repo.url, true) && isAllowedRepoLanguage(it.language) }
        return SyncResult(
            resolvedUrl = repo.url,
            name = repo.name.ifBlank { fallbackName ?: "CloudStream repository" },
            ecosystem = ecosystem,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "CloudStream repository synced (${extensions.size} extensions available).",
            addons = extensions.map { AddonSummary(it.internalName, it.name, it.version.toString(), it.description.orEmpty()) },
        )
    }

    override suspend fun sync(context: Context, url: String, fallbackName: String?): SyncResult {
        val extensions = ExtensionSources.all(context, force = true).items
            .filter { it.repoUrl.equals(url, true) && isAllowedRepoLanguage(it.language) }
        val name = ExtensionManager.state.value.repos.firstOrNull { it.url.equals(url, true) }?.name
            ?: fallbackName ?: ExtensionFormats.repoNameFromUrl(url)
        return SyncResult(
            resolvedUrl = url,
            name = name,
            ecosystem = ecosystem,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "CloudStream repository synced (${extensions.size} extensions available).",
            addons = extensions.map { AddonSummary(it.internalName, it.name, it.version.toString(), it.description.orEmpty()) },
        )
    }

    override suspend fun remove(context: Context, url: String) {
        ExtensionManager.removeRepository(context, url)
    }
}

object StremioAddonRepoAdapter : SourceRepoAdapter {
    override val ecosystem = SourceEcosystem.STREMIO

    override suspend fun addAndSync(context: Context, url: String, fallbackName: String?): SyncResult {
        val addon = StremioAddons.add(context, url).getOrThrow()
        return SyncResult(
            resolvedUrl = addon.manifestUrl,
            name = addon.name.ifBlank { fallbackName ?: "Stremio addon" },
            ecosystem = ecosystem,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Stremio addon manifest verified.",
            addons = listOf(AddonSummary(addon.id, addon.name, addon.version, addon.description, addon.types)),
        )
    }

    override suspend fun sync(context: Context, url: String, fallbackName: String?): SyncResult {
        val addon = StremioAddons.fetchManifest(context, url)
        return SyncResult(
            resolvedUrl = addon.manifestUrl,
            name = addon.name.ifBlank { fallbackName ?: "Stremio addon" },
            ecosystem = ecosystem,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Stremio addon manifest verified.",
            addons = listOf(AddonSummary(addon.id, addon.name, addon.version, addon.description, addon.types)),
        )
    }

    override suspend fun remove(context: Context, url: String) {
        StremioAddons.remove(context, url)
    }
}

class EcosystemScriptRepoAdapter(
    override val ecosystem: SourceEcosystem,
    private val target: SourceHub.Ecosystem,
) : SourceRepoAdapter {
    private fun runtimeCompatibility(): Compatibility {
        val adapter = EcosystemRegistry.adapters[target] ?: return Compatibility.UNSUPPORTED
        return if (FeatureFlags.isOn(adapter.flag)) Compatibility.SUPPORTED else Compatibility.UNSUPPORTED
    }

    override suspend fun addAndSync(context: Context, url: String, fallbackName: String?): SyncResult {
        val added = EcosystemRegistry.addRepo(context, url).getOrThrow()
        val compat = runtimeCompatibility()
        return SyncResult(
            resolvedUrl = url,
            name = added.name.ifBlank { fallbackName ?: ecosystem.label },
            ecosystem = ecosystem,
            compatibility = compat,
            compatibilityNote = "${ecosystem.label} repository synced (${added.plugins.size} providers).",
            addons = added.plugins.map { AddonSummary(it.id, it.name, it.version, types = it.types) },
        )
    }

    override suspend fun sync(context: Context, url: String, fallbackName: String?): SyncResult {
        val all = EcosystemRegistry.available(context).filter { it.first.url.equals(url, true) }
        val repoName = EcosystemRegistry.state.value.repos.firstOrNull { it.url.equals(url, true) }?.name
            ?: fallbackName ?: ecosystem.label
        val compat = runtimeCompatibility()
        return SyncResult(
            resolvedUrl = url,
            name = repoName,
            ecosystem = ecosystem,
            compatibility = compat,
            compatibilityNote = "${ecosystem.label} repository synced (${all.size} providers).",
            addons = all.map { (_, p) -> AddonSummary(p.id, p.name, p.version, types = p.types) },
        )
    }

    override suspend fun remove(context: Context, url: String) {
        EcosystemRegistry.removeRepo(context, url)
    }
}

class TachiyomiRepoAdapter(
    override val ecosystem: SourceEcosystem,
    private val kind: TachiyomiExtensions.Kind,
) : SourceRepoAdapter {
    override suspend fun addAndSync(context: Context, url: String, fallbackName: String?): SyncResult {
        val count = TachiyomiExtensions.addRepo(context, url, kind).getOrThrow()
        val normalized = TachiyomiExtensions.normalizeRepo(url)
        val entries = runCatching {
            TachiyomiExtensions.fetchIndex(context, TachiyomiExtensions.Repo(normalized, kind, fallbackName.orEmpty()))
        }.getOrDefault(emptyList()).filter { isAllowedRepoLanguage(it.lang) }
        return SyncResult(
            resolvedUrl = normalized,
            name = fallbackName ?: ecosystem.label,
            ecosystem = ecosystem,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "${ecosystem.label} repository synced ($count extensions).",
            addons = entries.map { AddonSummary(it.pkg, it.name, it.version, types = listOf(it.lang)) },
        )
    }

    override suspend fun sync(context: Context, url: String, fallbackName: String?): SyncResult {
        val entries = TachiyomiExtensions.fetchIndex(context, TachiyomiExtensions.Repo(url, kind, fallbackName.orEmpty()))
            .filter { isAllowedRepoLanguage(it.lang) }
        return SyncResult(
            resolvedUrl = url,
            name = fallbackName ?: ecosystem.label,
            ecosystem = ecosystem,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "${ecosystem.label} repository synced (${entries.size} extensions).",
            addons = entries.map { AddonSummary(it.pkg, it.name, it.version, types = listOf(it.lang)) },
        )
    }

    override suspend fun remove(context: Context, url: String) {
        TachiyomiExtensions.removeRepo(context, url)
    }
}

object MangayomiRepoAdapter : SourceRepoAdapter {
    override val ecosystem = SourceEcosystem.MANGAYOMI

    override suspend fun addAndSync(context: Context, url: String, fallbackName: String?): SyncResult {
        val count = JsSources.addRepo(context, url).getOrThrow()
        val normalized = JsSources.normalizeRepo(url)
        val entries = runCatching { JsSources.fetchIndex(context, normalized) }.getOrDefault(emptyList())
            .filter { isAllowedRepoLanguage(it.lang) }
        return SyncResult(
            resolvedUrl = normalized,
            name = fallbackName ?: "Mangayomi JS repository",
            ecosystem = ecosystem,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Mangayomi JS repository synced ($count extensions).",
            addons = entries.map { AddonSummary(it.id, it.name, it.version, types = listOf(it.lang)) },
        )
    }

    override suspend fun sync(context: Context, url: String, fallbackName: String?): SyncResult {
        val entries = JsSources.fetchIndex(context, url).filter { isAllowedRepoLanguage(it.lang) }
        return SyncResult(
            resolvedUrl = url,
            name = fallbackName ?: "Mangayomi JS repository",
            ecosystem = ecosystem,
            compatibility = Compatibility.SUPPORTED,
            compatibilityNote = "Mangayomi JS repository synced (${entries.size} extensions).",
            addons = entries.map { AddonSummary(it.id, it.name, it.version, types = listOf(it.lang)) },
        )
    }

    override suspend fun remove(context: Context, url: String) {
        JsSources.removeRepo(context, url)
    }
}
