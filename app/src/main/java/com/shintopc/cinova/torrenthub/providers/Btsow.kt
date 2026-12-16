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
import com.shintopc.cinova.torrenthub.network.getLong
import com.shintopc.cinova.torrenthub.network.getObject
import com.shintopc.cinova.torrenthub.network.getString
import com.shintopc.cinova.torrenthub.network.TorrentHubHttpClient
import com.shintopc.cinova.torrenthub.providers.SearchProvider
import com.shintopc.cinova.torrenthub.model.SearchProviderId
import com.shintopc.cinova.torrenthub.providers.TorrentDetailsProvider
import com.shintopc.cinova.torrenthub.util.FileSizeUtils
import com.shintopc.cinova.torrenthub.util.TorrentDateParser
import com.shintopc.cinova.torrenthub.util.TorrentUtils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray

class Btsow(private val networkClient: TorrentHubHttpClient) : SearchProvider, TorrentDetailsProvider {
    override val id = "btsow"
    override val name = "Btsow"
    override val url = "https://btsow.live"
    override val supportedCategories = setOf(TorrentCategory.Other)
    override val safety = SearchProviderSafety.Safe
    override val enabledByDefault = false

    private val resultsJsonParser = BtsowResultsJsonParser(id, name, url)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        // [{"search":"one"},30,3]
        val requestPayload = buildJsonArray {
            addJsonObject {
                put("search", JsonPrimitive(query))
            }
            // Num of results per page.
            add(JsonPrimitive(30))
            // Page number
            add(JsonPrimitive(1))
        }
        val requestUrl = "$API_BASE_URL/search"
        val responseJson = networkClient.postJson(url = requestUrl, payload = requestPayload)
            ?: return emptyList()

        return resultsJsonParser.parse(responseJson)
    }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val infoHash = detailsPageUrl.takeLastWhile { it != '/' }
        val requestPayload = buildJsonArray { add(JsonPrimitive(infoHash)) }
        val requestUrl = "$API_BASE_URL/magnet"
        val responseJson = networkClient.postJson(url = requestUrl, payload = requestPayload)
            ?: return null

        return BtsowDetailsJsonParser.parse(responseJson)
    }

    private companion object {
        private const val API_BASE_URL = "https://btsow.live/bts/data/api"
    }
}

private class BtsowResultsJsonParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
    private val providerUrl: String,
) {
    suspend fun parse(responseJson: JsonElement): List<TorrentItem> = withContext(Dispatchers.Default) {
        responseJson.asObject()
            .getArray("data")
            ?.map { it.asObject() }
            ?.mapNotNull {
                val torrentName = it.getString("name")
                    ?.replace("<em>", "")
                    ?.replace("</em>", "")
                    ?: return@mapNotNull null
                val infoHash = it.getString("hash")?.lowercase() ?: return@mapNotNull null
                val torrentId = TorrentUtils.createTorrentId(
                    providerId = providerId,
                    sourceId = infoHash,
                )
                val size = it.getLong("size")?.toFloat()?.let(FileSizeUtils::formatBytes)
                val magnetUri = TorrentUtils.createMagnetUri(infoHash)

                TorrentItem(
                    id = torrentId,
                    name = torrentName,
                    size = size,
                    providerName = providerName,
                    magnetUri = MagnetUriState.Available(magnetUri),
                    detailsPageUrl = "$providerUrl/magnet/detail/$infoHash",
                )
            }
            .orEmpty()
    }
}

private object BtsowDetailsJsonParser {
    suspend fun parse(responseJson: JsonElement): TorrentDetails? =
        withContext(Dispatchers.Default) {
            val dataObject = responseJson.asObject().getObject("data") ?: return@withContext null
            val infoHash = dataObject.getString("hash")?.lowercase() ?: return@withContext null
            val torrentName = dataObject.getString("name") ?: return@withContext null
            val size = dataObject.getLong("size")?.toFloat()?.let(FileSizeUtils::formatBytes)
            val uploadDate = dataObject.getLong("date")
                ?.let(TorrentDateParser::epochSecondToInstant)
            val lastChecked = dataObject.getLong("lastUpdateTime")
                ?.let(TorrentDateParser::epochSecondToInstant)

            TorrentDetails(
                infoHash = infoHash,
                name = torrentName,
                size = size,
                uploadDate = uploadDate,
                lastChecked = lastChecked,
                magnetUri = TorrentUtils.createMagnetUri(infoHash),
            )
        }
}