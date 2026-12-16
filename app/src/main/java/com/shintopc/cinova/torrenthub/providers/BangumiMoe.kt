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
import com.shintopc.cinova.torrenthub.model.TorrentDetails
import com.shintopc.cinova.torrenthub.network.asObject
import com.shintopc.cinova.torrenthub.network.getArray
import com.shintopc.cinova.torrenthub.network.getString
import com.shintopc.cinova.torrenthub.network.getUInt
import com.shintopc.cinova.torrenthub.network.TorrentHubHttpClient
import com.shintopc.cinova.torrenthub.providers.LatestTorrentsProvider
import com.shintopc.cinova.torrenthub.providers.SearchProvider
import com.shintopc.cinova.torrenthub.model.SearchProviderId
import com.shintopc.cinova.torrenthub.providers.TorrentDetailsProvider
import com.shintopc.cinova.torrenthub.util.TorrentDateParser
import com.shintopc.cinova.torrenthub.util.TorrentUtils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

class BangumiMoe(private val networkClient: TorrentHubHttpClient) :
    SearchProvider,
    LatestTorrentsProvider,
    TorrentDetailsProvider {
    override val id = "bangumimoe"
    override val name = "BangumiMoe"
    override val url = "https://bangumi.moe"
    override val supportedCategories = setOf(TorrentCategory.Anime)
    override val safety = SearchProviderSafety.Safe
    override val enabledByDefault = false

    private val resultsJsonParser = BangumiMoeResultsJsonParser(id, name, url)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val requestUrl = "$url/api/v2/torrent/search"
        val responseJson = networkClient.postJson(
            url = requestUrl,
            payload = buildJsonObject { put("query", JsonPrimitive(query)) },
        ) ?: return emptyList()

        return resultsJsonParser.parse(responseJson)
    }

    private suspend fun parseDetailsJson(json: JsonElement): TorrentDetails? =
        withContext(Dispatchers.Default) {
            val obj = json.asObject()
            val torrentName = obj.getString("title") ?: return@withContext null
            val magnetUri = obj.getString("magnet") ?: return@withContext null
            val infoHash = obj.getString("infohash")
                ?: TorrentUtils.getInfoHashFromMagnetUri(magnetUri)
            val size = obj.getString("size")
            val seeders = obj.getUInt("seeders")
            val peers = obj.getUInt("leechers")
            val uploadDate = obj.getString("publish_time")?.let(TorrentDateParser::parseIso)

            TorrentDetails(
                infoHash = infoHash,
                magnetUri = magnetUri,
                name = torrentName,
                size = size,
                seeders = seeders,
                peers = peers,
                uploadDate = uploadDate,
                category = TorrentCategory.Anime,
            )
        }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val torrentId = detailsPageUrl.takeLastWhile { it != '/' }
        val requestUrl = "https://bangumi.moe/api/torrent/fetch"
        val responseJson = networkClient.postJson(
            url = requestUrl,
            payload = buildJsonObject { put("_id", JsonPrimitive(torrentId)) }
        ) ?: return null

        return parseDetailsJson(responseJson)
    }

    override suspend fun getLatestTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = "$url/api/torrent/latest"
        val responseJson = networkClient.getJson(requestUrl) ?: return emptyList()

        return resultsJsonParser.parse(responseJson)
    }
}

private class BangumiMoeResultsJsonParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
    private val providerUrl: String,
) {
    suspend fun parse(json: JsonElement): List<TorrentItem> = withContext(Dispatchers.Default) {
        json.asObject()
            .getArray("torrents")
            ?.mapNotNull { it.asObject() }
            ?.mapNotNull { parseTorrentObject(it) }
            .orEmpty()
    }

    private fun parseTorrentObject(obj: JsonObject): TorrentItem? {
        val torrentName = obj.getString("title") ?: return null
        val magnetUri = obj.getString("magnet") ?: return null

        val torrentRemoteId = obj.getString("_id")
        val torrentId = TorrentUtils.createTorrentId(
            providerId = providerId,
            sourceId = torrentRemoteId ?: TorrentUtils.getInfoHashFromMagnetUri(magnetUri),
        )

        val size = obj.getString("size")
        val seeders = obj.getUInt("seeders")
        val peers = obj.getUInt("leechers")
        val uploadDate = obj.getString("publish_time")?.let(TorrentDateParser::parseIso)
        val detailsPageUrl = torrentRemoteId?.let { "$providerUrl/torrent/$it" }

        return TorrentItem(
            id = torrentId,
            name = torrentName,
            size = size,
            seeders = seeders,
            peers = peers,
            uploadDate = uploadDate,
            providerName = providerName,
            category = TorrentCategory.Anime,
            magnetUri = MagnetUriState.Available(magnetUri),
            detailsPageUrl = detailsPageUrl,
        )
    }
}