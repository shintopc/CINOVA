/*
 * CINOVA — Copyright (C) 2026 siamform
 * Licensed under the GNU General Public License v3.0 or later. See LICENSE and TRADEMARKS.md.
 * Do not remove or alter this notice.
 */
package com.shintopc.cinova.sources.directory

enum class SourceEcosystem(
    val label: String,
    val badge: String,
    val defaultCompatibility: Compatibility,
) {
    CLOUDSTREAM("CloudStream", "CloudStream", Compatibility.SUPPORTED),
    STREMIO("Stremio", "Stremio", Compatibility.SUPPORTED),
    SKYSTREAM("SkyStream", "SkyStream", Compatibility.SUPPORTED),
    VEGA("Vega", "Vega JS", Compatibility.SUPPORTED),
    NUVIO("Nuvio", "Nuvio", Compatibility.SUPPORTED),
    ANIYOMI("Aniyomi", "Aniyomi", Compatibility.SUPPORTED),
    MIHON("Mihon", "Mihon", Compatibility.SUPPORTED),
    MANGAYOMI("Mangayomi JS", "Mangayomi", Compatibility.SUPPORTED),
    HIKARI("Hikari", "Hikari", Compatibility.SUPPORTED),
    ZANGETSU("Zangetsu", "Zangetsu JS", Compatibility.SUPPORTED),
    UNSUPPORTED("Unsupported", "Unsupported", Compatibility.UNSUPPORTED),
    ;

    companion object {
        fun fromKey(raw: String?): SourceEcosystem = when (raw?.trim()?.lowercase()) {
            "cloudstream", "cs", "cloudstream-repo" -> CLOUDSTREAM
            "stremio", "stremio-addon" -> STREMIO
            "skystream", "skystream-repo" -> SKYSTREAM
            "vega", "vega-manifest" -> VEGA
            "nuvio", "nuvio-manifest" -> NUVIO
            "aniyomi" -> ANIYOMI
            "mihon" -> MIHON
            "mangayomi", "js", "javascript" -> MANGAYOMI
            "hikari", "hikari-repo" -> HIKARI
            "zangetsu", "zangetsu-repo" -> ZANGETSU
            else -> UNSUPPORTED
        }
    }
}

enum class Compatibility(val label: String) {
    SUPPORTED("Supported"),
    LIMITED("Limited"),
    UNSUPPORTED("Unsupported"),
}

enum class TrustClassification(val label: String) {
    OFFICIAL("Official"),
    COMMUNITY("Community"),
    UNVERIFIED("Unverified"),
    INCOMPATIBLE("Incompatible"),
    UNAVAILABLE("Unavailable"),
}

enum class DirectoryCollection(val label: String) {
    FEATURED("Featured"),
    POPULAR("Popular"),
    RECENT("Recently Updated"),
    ALL("All Sources"),
    OFFICIAL("Official"),
    COMMUNITY("Community"),
}

enum class DirectorySort(val label: String) {
    POPULARITY("Popularity"),
    RECENTLY_UPDATED("Recently updated"),
    NAME("Name"),
}

data class DirectoryRepo(
    val id: String,
    val name: String,
    val url: String,
    val description: String,
    val ecosystem: SourceEcosystem,
    val developer: String,
    val iconUrl: String? = null,
    val updatedAt: Long = 0L,
    val lastVerifiedAt: Long = 0L,
    val addonCount: Int? = null,
    val popularityScore: Double = 0.0,
    val stars: Int = 0,
    val isOfficial: Boolean = false,
    val isFeatured: Boolean = false,
    val compatibility: Compatibility = ecosystem.defaultCompatibility,
    val compatibilityNote: String? = null,
    val languages: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val adultOnly: Boolean = false,
    val trust: TrustClassification = if (isOfficial) TrustClassification.OFFICIAL else TrustClassification.COMMUNITY,
) {
    val isThirdParty: Boolean get() = !isOfficial
}

data class AddonSummary(
    val id: String,
    val name: String,
    val version: String = "",
    val description: String = "",
    val types: List<String> = emptyList(),
)

enum class SyncStatus(val label: String) {
    SYNCED("Synced"),
    SYNCING("Syncing"),
    ERROR("Error"),
    DISABLED("Disabled"),
}

data class AddedSourceRecord(
    val url: String,
    val name: String,
    val ecosystem: SourceEcosystem,
    val enabled: Boolean = true,
    val addedAt: Long = 0L,
    val lastSyncedAt: Long = 0L,
    val lastSyncError: String? = null,
    val addonCount: Int? = null,
    val isThirdParty: Boolean = true,
    val compatibility: Compatibility = ecosystem.defaultCompatibility,
    val compatibilityNote: String? = null,
    val addons: List<AddonSummary> = emptyList(),
) {
    val status: SyncStatus
        get() = when {
            !enabled -> SyncStatus.DISABLED
            lastSyncError != null -> SyncStatus.ERROR
            else -> SyncStatus.SYNCED
        }
}
