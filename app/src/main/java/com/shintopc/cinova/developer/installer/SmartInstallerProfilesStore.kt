/*
 * CINOVA — Copyright (C) 2026 shintopc
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.developer.installer

import android.content.Context
import com.shintopc.cinova.data.SafeJsonFile
import com.shintopc.cinova.profiles.Profiles
import com.shintopc.cinova.sources.directory.SourceEcosystem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Persists Smart Installer installation profiles and installation history per CINOVA user profile
 * using [SafeJsonFile], preserving profile isolation.
 */
object SmartInstallerProfilesStore {

    data class State(
        val profileId: String = Profiles.DEFAULT,
        val defaultProfileId: String = InstallerProfile.INDIA_SAFE_ID,
        val activeProfileId: String = InstallerProfile.INDIA_SAFE_ID,
        val profiles: List<InstallerProfile> = defaultProfiles(InstallerProfile.INDIA_SAFE_ID),
    )

    private val lock = Any()
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _history = MutableStateFlow<List<InstallHistoryEntry>>(emptyList())
    val history: StateFlow<List<InstallHistoryEntry>> = _history.asStateFlow()

    private const val MAX_HISTORY = 30

    private fun dirFor(context: Context, profileId: String): File =
        if (profileId == Profiles.DEFAULT) {
            context.applicationContext.filesDir
        } else {
            File(context.applicationContext.filesDir, "profiles/$profileId").apply { mkdirs() }
        }

    private fun profilesFile(context: Context, profileId: String): File =
        File(dirFor(context, profileId), "smart_installer_profiles.json")

    private fun historyFile(context: Context, profileId: String): File =
        File(dirFor(context, profileId), "smart_installer_history.json")

    fun defaultProfiles(defaultId: String = InstallerProfile.INDIA_SAFE_ID): List<InstallerProfile> = listOf(
        InstallerProfile.indiaSafe(isDefault = defaultId == InstallerProfile.INDIA_SAFE_ID),
        InstallerProfile.internationalSafe(isDefault = defaultId == InstallerProfile.INTERNATIONAL_SAFE_ID),
    )

    fun loadForProfile(context: Context, profileId: String = Profiles.currentId(context)): State = synchronized(lock) {
        val loadedProfiles = SafeJsonFile.read(profilesFile(context, profileId)) { decodeState(it, profileId) }.value
        val next = loadedProfiles ?: State(profileId = profileId)
        _state.value = next

        val loadedHistory = SafeJsonFile.read(historyFile(context, profileId)) { decodeHistory(it) }.value.orEmpty()
        _history.value = loadedHistory
        NsfwStrictPolicyEngine.syncFromActiveProfile(activeProfile())
        next
    }

    fun activeProfile(): InstallerProfile {
        val s = _state.value
        return s.profiles.firstOrNull { it.id == s.activeProfileId }
            ?: s.profiles.firstOrNull { it.id == s.defaultProfileId }
            ?: s.profiles.firstOrNull()
            ?: InstallerProfile.indiaSafe(true)
    }

    fun selectActiveProfile(context: Context, installerProfileId: String, appProfileId: String = Profiles.currentId(context)) {
        updateState(context, appProfileId) { s ->
            if (s.profiles.any { it.id == installerProfileId }) s.copy(activeProfileId = installerProfileId) else s
        }
        NsfwStrictPolicyEngine.syncFromActiveProfile(activeProfile())
    }

    fun setDefaultProfile(context: Context, installerProfileId: String, appProfileId: String = Profiles.currentId(context)) {
        updateState(context, appProfileId) { s ->
            if (s.profiles.none { it.id == installerProfileId }) return@updateState s
            s.copy(
                defaultProfileId = installerProfileId,
                profiles = s.profiles.map { it.copy(isDefault = it.id == installerProfileId) },
            )
        }
    }

    fun saveCustomProfile(
        context: Context,
        profile: InstallerProfile,
        appProfileId: String = Profiles.currentId(context),
    ): InstallerProfile = synchronized(lock) {
        val cleanName = profile.name.trim().ifBlank { "Custom Profile" }
        val targetId = profile.id.ifBlank { "custom_${UUID.randomUUID().toString().take(8)}" }
        val baseNormalized = profile.copy(
            id = targetId,
            name = cleanName,
            description = profile.description.trim(),
            iconKey = profile.iconKey.ifBlank { "shield" },
            isBuiltIn = false,
            countryCode = profile.countryCode.trim().uppercase().ifBlank { "IN" },
            preferredLanguages = profile.preferredLanguages.map { SafetyClassifier.normalizeLanguage(it) }.filter { it.isNotBlank() }.distinct(),
            prioritizeIndianRegional = profile.regionalPriority == RegionalPriority.INDIA ||
                (profile.regionalPriority == RegionalPriority.CUSTOM && ("IN" in profile.customPriorityCountries || "India" in profile.customPriorityRegions)),
            safetyPolicy = profile.adultContentPolicy.safetyPolicy,
            version = InstallerProfile.CURRENT_VERSION,
        )
        val normalized = NsfwStrictPolicyEngine.validateImportedProfile(baseNormalized)
        updateState(context, appProfileId) { s ->
            val exists = s.profiles.any { it.id == normalized.id }
            val updatedList = if (exists) {
                s.profiles.map { if (it.id == normalized.id) normalized.copy(isDefault = it.isDefault) else it }
            } else {
                s.profiles + normalized.copy(isDefault = false)
            }
            s.copy(profiles = updatedList, activeProfileId = normalized.id)
        }
        NsfwStrictPolicyEngine.syncFromActiveProfile(normalized)
        normalized
    }

    fun renameCustomProfile(
        context: Context,
        installerProfileId: String,
        newName: String,
        appProfileId: String = Profiles.currentId(context),
    ): Boolean {
        val clean = newName.trim()
        if (clean.isEmpty()) return false
        var changed = false
        updateState(context, appProfileId) { s ->
            val target = s.profiles.firstOrNull { it.id == installerProfileId && !it.isBuiltIn } ?: return@updateState s
            changed = true
            s.copy(profiles = s.profiles.map { if (it.id == target.id) it.copy(name = clean) else it })
        }
        return changed
    }

    fun duplicateProfile(
        context: Context,
        sourceId: String,
        newName: String? = null,
        appProfileId: String = Profiles.currentId(context),
    ): InstallerProfile? {
        val source = _state.value.profiles.firstOrNull { it.id == sourceId } ?: return null
        val copyName = newName?.trim()?.ifBlank { null } ?: "${source.name} Copy"
        val duplicated = source.copy(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            name = copyName,
            isBuiltIn = false,
            isDefault = false,
        )
        return saveCustomProfile(context, duplicated, appProfileId)
    }

    fun deleteCustomProfile(
        context: Context,
        installerProfileId: String,
        appProfileId: String = Profiles.currentId(context),
    ): Boolean {
        var deleted = false
        updateState(context, appProfileId) { s ->
            val target = s.profiles.firstOrNull { it.id == installerProfileId && !it.isBuiltIn } ?: return@updateState s
            deleted = true
            val remaining = s.profiles.filterNot { it.id == target.id }
            val nextDefault = if (s.defaultProfileId == target.id) InstallerProfile.INDIA_SAFE_ID else s.defaultProfileId
            val nextActive = if (s.activeProfileId == target.id) nextDefault else s.activeProfileId
            s.copy(
                defaultProfileId = nextDefault,
                activeProfileId = nextActive,
                profiles = remaining.map { it.copy(isDefault = it.id == nextDefault) },
            )
        }
        return deleted
    }

    fun recordHistory(
        context: Context,
        entry: InstallHistoryEntry,
        appProfileId: String = Profiles.currentId(context),
    ) = synchronized(lock) {
        val next = (listOf(entry) + _history.value).take(MAX_HISTORY)
        _history.value = next
        SafeJsonFile.write(historyFile(context, appProfileId), encodeHistory(next))
    }

    private fun updateState(context: Context, appProfileId: String, transform: (State) -> State) = synchronized(lock) {
        val current = if (_state.value.profileId == appProfileId) _state.value else loadForProfile(context, appProfileId)
        val next = transform(current).copy(profileId = appProfileId)
        _state.value = next
        SafeJsonFile.write(profilesFile(context, appProfileId), encodeState(next))
    }

    internal fun encodeState(state: State): String = JSONObject().apply {
        put("profileId", state.profileId)
        put("defaultProfileId", state.defaultProfileId)
        put("activeProfileId", state.activeProfileId)
        put(
            "profiles",
            JSONArray().apply {
                state.profiles.forEach { p ->
                    put(
                        JSONObject().apply {
                            put("version", p.version)
                            put("id", p.id)
                            put("name", p.name)
                            put("description", p.description)
                            put("iconKey", p.iconKey)
                            put("isBuiltIn", p.isBuiltIn)
                            put("isDefault", p.isDefault)
                            put("countryCode", p.countryCode)
                            put("preferredLanguages", JSONArray(p.preferredLanguages))
                            put("regionalPriority", p.regionalPriority.name)
                            put("customPriorityCountries", JSONArray(p.customPriorityCountries.sorted()))
                            put("customPriorityRegions", JSONArray(p.customPriorityRegions.sorted()))
                            put("prioritizeIndianRegional", p.prioritizeIndianRegional)
                            put("categories", JSONArray(p.categories.sorted()))
                            put("ecosystems", JSONArray(p.ecosystems.map { it.name }.sorted()))
                            put("adultContentPolicy", p.adultContentPolicy.name)
                            put("safetyPolicy", p.safetyPolicy.name)
                            put("nsfwStrictMode", p.nsfwStrictMode)
                            put("includeLimitedCompatibility", p.includeLimitedCompatibility)
                            put("includeUnverifiedReposInReview", p.includeUnverifiedReposInReview)
                            put("autoSelectRepositories", p.autoSelectRepositories)
                            put("autoDiscoverExtensions", p.autoDiscoverExtensions)
                            put("autoSelectExtensions", p.autoSelectExtensions)
                            put("requireReviewBeforeInstall", p.requireReviewBeforeInstall)
                        },
                    )
                }
            },
        )
    }.toString()

    internal fun decodeState(text: String, expectedProfileId: String): State {
        val o = JSONObject(text)
        val defaultId = o.optString("defaultProfileId").ifBlank { InstallerProfile.INDIA_SAFE_ID }
        val activeId = o.optString("activeProfileId").ifBlank { defaultId }
        val arr = o.optJSONArray("profiles") ?: JSONArray()
        val parsed = (0 until arr.length()).mapNotNull { i ->
            val p = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = p.optString("id").ifBlank { return@mapNotNull null }
            val name = p.optString("name").ifBlank { id }
            val builtIn = p.optBoolean("isBuiltIn", false)
            val langs = p.optJSONArray("preferredLanguages").toStringList()
            val cats = p.optJSONArray("categories").toStringList().toSet()
            val ecos = p.optJSONArray("ecosystems").toStringList()
                .mapNotNull { runCatching { SourceEcosystem.valueOf(it) }.getOrNull() }
                .toSet()
            val policy = runCatching { SafetyPolicy.valueOf(p.optString("safetyPolicy")) }
                .getOrDefault(SafetyPolicy.STRICT_SAFE)
            val adultPolicy = runCatching { AdultContentPolicy.valueOf(p.optString("adultContentPolicy")) }
                .getOrDefault(AdultContentPolicy.fromSafetyPolicy(policy))
            val legacyIndia = p.optBoolean("prioritizeIndianRegional", id == InstallerProfile.INDIA_SAFE_ID)
            val regionalPriority = runCatching { RegionalPriority.valueOf(p.optString("regionalPriority")) }
                .getOrDefault(if (legacyIndia) RegionalPriority.INDIA else RegionalPriority.INTERNATIONAL)
            val countryCode = p.optString("countryCode").trim().uppercase().ifBlank {
                if (regionalPriority == RegionalPriority.INDIA) "IN" else "US"
            }
            val defaultDesc = when (id) {
                InstallerProfile.INDIA_SAFE_ID -> InstallerProfile.indiaSafe().description
                InstallerProfile.INTERNATIONAL_SAFE_ID -> InstallerProfile.internationalSafe().description
                else -> ""
            }
            val defaultIcon = when (id) {
                InstallerProfile.INDIA_SAFE_ID -> "india"
                InstallerProfile.INTERNATIONAL_SAFE_ID -> "globe"
                else -> "shield"
            }
            val nsfwStrict = p.optBoolean("nsfwStrictMode", false)
            NsfwStrictPolicyEngine.validateImportedProfile(
                InstallerProfile(
                    id = id,
                    name = name,
                    description = p.optString("description").ifBlank { defaultDesc },
                    iconKey = p.optString("iconKey").ifBlank { defaultIcon },
                    isBuiltIn = builtIn,
                    isDefault = id == defaultId,
                    countryCode = countryCode,
                    preferredLanguages = langs,
                    regionalPriority = regionalPriority,
                    customPriorityCountries = p.optJSONArray("customPriorityCountries").toStringList().toSet(),
                    customPriorityRegions = p.optJSONArray("customPriorityRegions").toStringList().toSet(),
                    prioritizeIndianRegional = legacyIndia,
                    categories = cats,
                    ecosystems = ecos,
                    adultContentPolicy = adultPolicy,
                    safetyPolicy = adultPolicy.safetyPolicy,
                    nsfwStrictMode = nsfwStrict,
                    includeLimitedCompatibility = p.optBoolean("includeLimitedCompatibility", true),
                    includeUnverifiedReposInReview = p.optBoolean("includeUnverifiedReposInReview", true),
                    autoSelectRepositories = p.optBoolean("autoSelectRepositories", true),
                    autoDiscoverExtensions = p.optBoolean("autoDiscoverExtensions", true),
                    autoSelectExtensions = p.optBoolean("autoSelectExtensions", true),
                    requireReviewBeforeInstall = p.optBoolean("requireReviewBeforeInstall", true),
                    version = p.optInt("version", InstallerProfile.CURRENT_VERSION),
                ),
            )
        }
        val merged = buildList {
            val byId = parsed.associateBy { it.id }
            add(byId[InstallerProfile.INDIA_SAFE_ID] ?: InstallerProfile.indiaSafe(defaultId == InstallerProfile.INDIA_SAFE_ID))
            add(byId[InstallerProfile.INTERNATIONAL_SAFE_ID] ?: InstallerProfile.internationalSafe(defaultId == InstallerProfile.INTERNATIONAL_SAFE_ID))
            parsed.filter { !it.isBuiltIn && it.id != InstallerProfile.INDIA_SAFE_ID && it.id != InstallerProfile.INTERNATIONAL_SAFE_ID }
                .forEach { add(it) }
        }.map { it.copy(isDefault = it.id == defaultId) }
        val validActive = if (merged.any { it.id == activeId }) activeId else defaultId
        return State(
            profileId = o.optString("profileId").ifBlank { expectedProfileId },
            defaultProfileId = defaultId,
            activeProfileId = validActive,
            profiles = merged,
        )
    }

    internal fun encodeHistory(entries: List<InstallHistoryEntry>): String = JSONArray().apply {
        entries.forEach { e ->
            put(
                JSONObject().apply {
                    put("id", e.id)
                    put("profileId", e.profileId)
                    put("installerProfileId", e.installerProfileId)
                    put("timestamp", e.timestamp)
                    put("total", e.total)
                    put("installedCount", e.installedCount)
                    put("skippedCount", e.skippedCount)
                    put("incompatibleCount", e.incompatibleCount)
                    put("failedCount", e.failedCount)
                    put("cancelled", e.cancelled)
                    put("ecosystems", JSONArray(e.ecosystems.map { it.name }))
                    put("failedNames", JSONArray(e.failedNames))
                },
            )
        }
    }.toString()

    internal fun decodeHistory(text: String): List<InstallHistoryEntry> {
        val arr = JSONArray(text)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            InstallHistoryEntry(
                id = o.optString("id").ifBlank { return@mapNotNull null },
                profileId = o.optString("profileId").ifBlank { Profiles.DEFAULT },
                installerProfileId = o.optString("installerProfileId").ifBlank { InstallerProfile.INDIA_SAFE_ID },
                timestamp = o.optLong("timestamp", 0L),
                total = o.optInt("total", 0),
                installedCount = o.optInt("installedCount", 0),
                skippedCount = o.optInt("skippedCount", 0),
                incompatibleCount = o.optInt("incompatibleCount", 0),
                failedCount = o.optInt("failedCount", 0),
                cancelled = o.optBoolean("cancelled", false),
                ecosystems = o.optJSONArray("ecosystems").toStringList()
                    .mapNotNull { runCatching { SourceEcosystem.valueOf(it) }.getOrNull() },
                failedNames = o.optJSONArray("failedNames").toStringList(),
            )
        }
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { idx -> optString(idx).takeIf { it.isNotBlank() } }
    }

    @androidx.annotation.VisibleForTesting
    internal fun resetForTests() = synchronized(lock) {
        _state.value = State()
        _history.value = emptyList()
        NsfwStrictPolicyEngine.syncFromActiveProfile(_state.value.profiles.first())
        NsfwStrictPolicyEngine.clearBlockedReport()
        NsfwStrictPolicyEngine.invalidateCache()
    }
}
