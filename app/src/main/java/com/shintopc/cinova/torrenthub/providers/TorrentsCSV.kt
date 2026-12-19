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
import com.shintopc.cinova.torrenthub.network.asObject
import com.shintopc.cinova.torrenthub.network.getArray
import com.shintopc.cinova.torrenthub.network.getLong
import com.shintopc.cinova.torrenthub.network.getString
import com.shintopc.cinova.torrenthub.network.getUInt
import com.shintopc.cinova.torrenthub.network.TorrentHubHttpClient
import com.shintopc.cinova.torrenthub.providers.SearchProvider
import com.shintopc.cinova.torrenthub.util.FileSizeUtils
import com.shintopc.cinova.torrenthub.util.TorrentDateParser
import com.shintopc.cinova.torrenthub.util.TorrentUtils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

class TorrentsCSV(private val networkClient: TorrentHubHttpClient) : SearchProvider {
    override val id = "torrentscsv"
    override val name = "TorrentsCSV"
    override val url = "https://torrents-csv.com"
    override val supportedCategories = setOf(TorrentCategory.Other)
    override val safety = SearchProviderSafety.Safe
    override val enabledByDefault = true

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/service")
            append("/search")
            append("?q=$query")
        }

        val responseJson = networkClient.getJson(url = requestUrl) ?: return emptyList()

        val torrents = withContext(Dispatchers.Default) {
            responseJson
                .asObject()
                .getArray("torrents")
                ?.map { arrayRawItem -> arrayRawItem.asObject() }
                ?.mapNotNull { torrentObject ->
                    parseTorrentObject(torrentObject = torrentObject)
                }
        }

        return torrents.orEmpty()
    }

    /**
     * Parses the torrent object and returns the [TorrentItem], if the object has
     * a expected layout. Visit [torrents-csv.com](https://torrents-csv.com/)
     * for more info.
     *
     * Object layout (only shown necessary fields):
     *
     *     name:         <string>
     *     infohash:     <string>
     *     size_bytes:   <number>
     *     seeders:      <number>
     *     leechers:     <number>
     *     created_unix: <number>
     * */
    private fun parseTorrentObject(torrentObject: JsonObject): TorrentItem? {
        val name = torrentObject.getString("name") ?: return null
        val infoHash = torrentObject.getString("infohash") ?: return null
        val torrentRemoteId = torrentObject.getLong("id") ?: return null
        val torrentId = TorrentUtils.createTorrentId(
            providerId = id,
            sourceId = torrentRemoteId.toString(),
        )
        val magnetUri = TorrentUtils.createMagnetUri(infoHash)
        val size = torrentObject.getLong("size_bytes")
            ?.toFloat()
            ?.let(FileSizeUtils::formatBytes)
        val seeders = torrentObject.getUInt("seeders")
        val peers = torrentObject.getUInt("leechers")
        val uploadDate = torrentObject.getLong("created_unix")
            ?.let(TorrentDateParser::epochSecondToInstant)

        return TorrentItem(
            id = torrentId,
            name = name,
            size = size,
            seeders = seeders,
            peers = peers,
            providerName = this.name,
            uploadDate = uploadDate,
            category = TorrentCategory.Other,
            magnetUri = MagnetUriState.Available(magnetUri),
        )
    }
}