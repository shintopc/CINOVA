/*
 * Adapted from TorrentSearch (https://github.com/prajwalch/TorrentSearch)
 * Copyright (c) 2026 Prajwal Chapagain
 * Licensed under the MIT License.
 *
 * Integrated into CINOVA (com.shintopc.cinova.torrenthub).
 */
package com.shintopc.cinova.torrenthub.model

import kotlinx.serialization.Serializable
import java.time.Instant

typealias SearchProviderId = String

enum class TorrentCategory(val label: String, val isNSFW: Boolean = false) {
    All("All"),
    Anime("Anime"),
    Apps("Apps"),
    Books("Books"),
    Games("Games"),
    Movies("Movies"),
    Music("Music"),
    Porn("Adult", isNSFW = true),
    Series("Series"),
    Other("Other");

    companion object {
        fun visibleCategories(safeMode: Boolean): List<TorrentCategory> =
            if (safeMode) entries.filter { !it.isNSFW } else entries.toList()
    }
}

sealed interface MagnetUriState {
    data class Available(val value: String) : MagnetUriState
    data class RequiresFetch(val url: String) : MagnetUriState
}

data class TorrentItem(
    val id: String,
    val name: String,
    val size: String? = null,
    val seeders: UInt? = null,
    val peers: UInt? = null,
    val providerId: SearchProviderId = "",
    val providerName: String,
    val uploadDate: Instant? = null,
    val category: TorrentCategory? = null,
    val detailsPageUrl: String? = null,
    val magnetUri: MagnetUriState,
    val fileDownloadLink: String? = null,
) {
    val isNSFW: Boolean get() = category?.isNSFW ?: false
    val isDead: Boolean get() = (seeders == 0u && peers == 0u)

    fun availableMagnetOrNull(): String? = (magnetUri as? MagnetUriState.Available)?.value
}

data class TorrentDetails(
    val infoHash: String? = null,
    val name: String,
    val size: String? = null,
    val seeders: UInt? = null,
    val peers: UInt? = null,
    val uploadDate: Instant? = null,
    val category: TorrentCategory? = null,
    val uploader: String? = null,
    val lastChecked: Instant? = null,
    val description: String? = null,
    val posterUrl: String? = null,
    val screenshotUrls: List<String> = emptyList(),
    val magnetUri: String? = null,
    val fileDownloadLink: String? = null,
    val providerName: String = "",
    val detailsPageUrl: String = "",
)

sealed interface GetTorrentDetailsResponse {
    data class Success(val details: TorrentDetails) : GetTorrentDetailsResponse
    data object UnsupportedUrl : GetTorrentDetailsResponse
    data object Unavailable : GetTorrentDetailsResponse
    data class Error(val message: String) : GetTorrentDetailsResponse
}

enum class SearchProviderSafety {
    Safe,
    Unsafe,
}

data class SearchProviderInfo(
    val id: SearchProviderId,
    val name: String,
    val url: String,
    val supportedCategories: Set<TorrentCategory>,
    val safety: SearchProviderSafety,
    val isEnabled: Boolean,
    val isTorznab: Boolean = false,
    val lastError: String? = null,
    val isAvailable: Boolean? = null,
)

data class SearchProviderError(
    val providerId: SearchProviderId,
    val providerName: String,
    val message: String,
)

enum class SortCriteria(val label: String) {
    Seeders("Seeders"),
    Peers("Peers"),
    FileSize("Size"),
    Date("Date"),
    Name("Name");

    companion object {
        val Default = Seeders
    }
}

enum class SortOrder(val label: String) {
    Descending("Descending"),
    Ascending("Ascending");

    companion object {
        val Default = Descending
    }
}

data class SortOptions(
    val criteria: SortCriteria = SortCriteria.Default,
    val order: SortOrder = SortOrder.Default,
)

data class SearchResultsState(
    val torrents: List<TorrentItem> = emptyList(),
    val errors: List<SearchProviderError> = emptyList(),
    val completedProviders: Int = 0,
    val totalProviders: Int = 0,
    val duplicatesRemoved: Int = 0,
)

@Serializable
data class TorznabConfig(
    val id: String,
    val name: String,
    val url: String,
    val apiKey: String,
    val supportedCategories: Set<TorrentCategory> = setOf(
        TorrentCategory.Movies,
        TorrentCategory.Series,
        TorrentCategory.Anime,
        TorrentCategory.Apps,
        TorrentCategory.Books,
        TorrentCategory.Games,
        TorrentCategory.Music,
        TorrentCategory.Other,
    ),
)

@Serializable
data class BookmarkedTorrent(
    val id: String,
    val infoHash: String,
    val name: String,
    val size: String? = null,
    val seeders: Long? = null,
    val peers: Long? = null,
    val providerId: String = "",
    val providerName: String,
    val uploadDateEpochMs: Long? = null,
    val category: TorrentCategory? = null,
    val detailsPageUrl: String? = null,
    val magnetUri: String? = null,
    val fileDownloadLink: String? = null,
    val bookmarkedAtEpochMs: Long = System.currentTimeMillis(),
) {
    fun toTorrentItem(): TorrentItem = TorrentItem(
        id = id,
        name = name,
        size = size,
        seeders = seeders?.toUInt(),
        peers = peers?.toUInt(),
        providerId = providerId,
        providerName = providerName,
        uploadDate = uploadDateEpochMs?.let { Instant.ofEpochMilli(it) },
        category = category,
        detailsPageUrl = detailsPageUrl,
        magnetUri = magnetUri?.let { MagnetUriState.Available(it) }
            ?: MagnetUriState.RequiresFetch(detailsPageUrl.orEmpty()),
        fileDownloadLink = fileDownloadLink,
    )
}

@Serializable
data class ViewedTorrentEntry(
    val id: String,
    val infoHash: String = "",
    val name: String,
    val size: String? = null,
    val seeders: Long? = null,
    val peers: Long? = null,
    val providerId: String = "",
    val providerName: String,
    val uploadDateEpochMs: Long? = null,
    val category: TorrentCategory? = null,
    val detailsPageUrl: String? = null,
    val magnetUri: String? = null,
    val fileDownloadLink: String? = null,
    val viewedAtEpochMs: Long = System.currentTimeMillis(),
) {
    fun toTorrentItem(): TorrentItem = TorrentItem(
        id = id,
        name = name,
        size = size,
        seeders = seeders?.toUInt(),
        peers = peers?.toUInt(),
        providerId = providerId,
        providerName = providerName,
        uploadDate = uploadDateEpochMs?.let { Instant.ofEpochMilli(it) },
        category = category,
        detailsPageUrl = detailsPageUrl,
        magnetUri = magnetUri?.let { MagnetUriState.Available(it) }
            ?: MagnetUriState.RequiresFetch(detailsPageUrl.orEmpty()),
        fileDownloadLink = fileDownloadLink,
    )
}

@Serializable
data class SearchHistoryEntry(
    val query: String,
    val lastSearchedAtEpochMs: Long = System.currentTimeMillis(),
)
