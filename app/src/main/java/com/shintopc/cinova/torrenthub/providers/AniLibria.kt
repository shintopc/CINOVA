/*
 * Adapted from TorrentSearch (https://github.com/prajwalch/TorrentSearch)
 * Copyright (c) 2026 Prajwal Chapagain
 * Licensed under the MIT License.
 */
package com.shintopc.cinova.torrenthub.providers

import com.shintopc.cinova.torrenthub.model.TorrentCategory
import com.shintopc.cinova.torrenthub.model.MagnetUriState
import com.shintopc.cinova.torrenthub.model.SearchProviderSafety
import com.shintopc.cinova.torrenthub.model.TorrentItem
import com.shintopc.cinova.torrenthub.network.asArray
import com.shintopc.cinova.torrenthub.network.asObject
import com.shintopc.cinova.torrenthub.network.getLong
import com.shintopc.cinova.torrenthub.network.getObject
import com.shintopc.cinova.torrenthub.network.getString
import com.shintopc.cinova.torrenthub.network.getUInt
import com.shintopc.cinova.torrenthub.network.TorrentHubHttpClient
import com.shintopc.cinova.torrenthub.providers.SearchProvider
import com.shintopc.cinova.torrenthub.util.FileSizeUtils
import com.shintopc.cinova.torrenthub.util.TorrentDateParser
import com.shintopc.cinova.torrenthub.util.TorrentUtils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/**
 * Provider implementation backed by the public [AniLibria API](https://anilibria.top/api/v1).
 *
 * The search endpoint returns matching releases. The torrents for each release
 * are fetched from a separate endpoint, then mapped to magnet-based [TorrentItem]s.
 */
class AniLibria(private val networkClient: TorrentHubHttpClient) : SearchProvider {
    override val id = "anilibria"
    override val name = "AniLibria"
    override val url = "https://www.anilibria.top"
    override val supportedCategories = setOf(TorrentCategory.Anime)
    override val safety = SearchProviderSafety.Safe
    override val enabledByDefault = false

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val searchUrl = buildString {
            append(API_URL)
            append("/app/search/releases")
            append("?query=$query")
        }
        val responseJson = networkClient.getJson(url = searchUrl) ?: return emptyList()

        val releaseIds = withContext(Dispatchers.Default) {
            responseJson
                .asArray()
                .map { it.asObject() }
                .mapNotNull { it.getLong("id") }
                .take(MAX_RELEASES)
        }

        return coroutineScope {
            releaseIds
                .map { releaseId -> async { fetchReleaseTorrents(releaseId) } }
                .awaitAll()
                .flatten()
        }
    }

    /** Fetches and parses the torrents that belong to a single release. */
    private suspend fun fetchReleaseTorrents(releaseId: Long): List<TorrentItem> {
        val torrentsUrl = "$API_URL/anime/torrents/release/$releaseId"
        val responseJson = networkClient.getJson(url = torrentsUrl) ?: return emptyList()

        return withContext(Dispatchers.Default) {
            responseJson
                .asArray()
                .map { it.asObject() }
                .mapNotNull { parseTorrentObject(it) }
        }
    }

    /**
     * Parses a single torrent entry into a [TorrentItem], or returns `null` if a
     * required field is missing.
     *
     * Example structure (only the used fields are shown):
     *
     *     hash:       <string>
     *     label:      <string>
     *     size:       <number>
     *     magnet:     <string>
     *     seeders:    <number>
     *     leechers:   <number>
     *     created_at: <ISO 8601 string>
     *     release:    { name: { english, main }, alias: <string> }
     */
    private fun parseTorrentObject(obj: JsonObject): TorrentItem? {
        val infoHash = obj.getString("hash") ?: return null

        val torrentRemoteId = obj.getLong("id")?.toString()
        val torrentId = TorrentUtils.createTorrentId(
            providerId = id,
            sourceId = torrentRemoteId ?: infoHash,
        )

        val release = obj.getObject("release")
        val name = obj.getString("label") ?: run {
            release?.getObject("name")?.let {
                it.getString("english") ?: it.getString("main")
            }
        } ?: return null

        val size = obj.getLong("size")?.toFloat()?.let(FileSizeUtils::formatBytes)
        val magnetUri = obj.getString("magnet") ?: TorrentUtils.createMagnetUri(infoHash)
        val seeders = obj.getUInt("seeders")
        val peers = obj.getUInt("leechers")
        val uploadDate = obj.getString("created_at")?.let(TorrentDateParser::parseIso)
        val descriptionPageUrl = release?.getString("alias")?.let {
            "$url/anime/releases/release/$it"
        }

        return TorrentItem(
            id = torrentId,
            name = name,
            size = size,
            seeders = seeders,
            peers = peers,
            providerName = this.name,
            uploadDate = uploadDate,
            category = TorrentCategory.Anime,
            detailsPageUrl = descriptionPageUrl,
            magnetUri = MagnetUriState.Available(magnetUri),
        )
    }

    private companion object {
        private const val API_URL = "https://anilibria.top/api/v1"

        /** Maximum number of matched releases to fetch torrents for. */
        private const val MAX_RELEASES = 15
    }
}