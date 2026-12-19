/*
 * Adapted from TorrentSearch (https://github.com/prajwalch/TorrentSearch)
 * Copyright (c) 2026 Prajwal Chapagain
 * Licensed under the MIT License.
 */
package com.shintopc.cinova.torrenthub.providers

import com.shintopc.cinova.torrenthub.model.SearchProviderId
import com.shintopc.cinova.torrenthub.model.SearchProviderSafety
import com.shintopc.cinova.torrenthub.model.TorrentCategory
import com.shintopc.cinova.torrenthub.model.TorrentDetails
import com.shintopc.cinova.torrenthub.model.TorrentItem

interface SearchProvider {
    val id: SearchProviderId
    val name: String
    val url: String
    val cloudflareSolverUrl: String? get() = null
    val supportedCategories: Set<TorrentCategory> get() = emptySet()
    val safety: SearchProviderSafety
    val isCloudflareProtected: Boolean get() = false
    val enabledByDefault: Boolean

    suspend fun search(query: String, category: TorrentCategory): List<TorrentItem>
}

interface LatestTorrentsProvider : SearchProvider {
    suspend fun getLatestTorrents(category: TorrentCategory = TorrentCategory.All): List<TorrentItem>
}

interface TopTorrentsProvider : SearchProvider {
    suspend fun getTopTorrents(category: TorrentCategory = TorrentCategory.All): List<TorrentItem>
}

interface TorrentDetailsProvider : SearchProvider {
    val alternateUrlDomains: List<String> get() = emptyList()
    suspend fun getDetails(detailsPageUrl: String): TorrentDetails?
}

interface MagnetUriProvider : SearchProvider {
    suspend fun getMagnetUri(url: String): String
}
