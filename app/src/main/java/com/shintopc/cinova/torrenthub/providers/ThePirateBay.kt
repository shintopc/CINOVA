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
import com.shintopc.cinova.torrenthub.network.asArray
import com.shintopc.cinova.torrenthub.network.asObject
import com.shintopc.cinova.torrenthub.network.getLong
import com.shintopc.cinova.torrenthub.network.getString
import com.shintopc.cinova.torrenthub.network.TorrentHubHttpClient
import com.shintopc.cinova.torrenthub.providers.LatestTorrentsProvider
import com.shintopc.cinova.torrenthub.providers.SearchProvider
import com.shintopc.cinova.torrenthub.model.SearchProviderId
import com.shintopc.cinova.torrenthub.providers.TopTorrentsProvider
import com.shintopc.cinova.torrenthub.providers.TorrentDetailsProvider
import com.shintopc.cinova.torrenthub.util.FileSizeUtils
import com.shintopc.cinova.torrenthub.util.TorrentDateParser
import com.shintopc.cinova.torrenthub.util.TorrentUtils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

class ThePirateBay(private val networkClient: TorrentHubHttpClient) :
    SearchProvider,
    TorrentDetailsProvider,
    LatestTorrentsProvider,
    TopTorrentsProvider {
    override val id = "thepiratebay"
    override val name = "ThePirateBay"
    override val url = "https://thepiratebay.org"
    override val supportedCategories = setOf(
        TorrentCategory.Apps,
        TorrentCategory.Books,
        TorrentCategory.Games,
        TorrentCategory.Movies,
        TorrentCategory.Music,
        TorrentCategory.Porn,
        TorrentCategory.Series,
        TorrentCategory.Other,
    )
    override val safety = SearchProviderSafety.Unsafe
    override val enabledByDefault = false
    override val alternateUrlDomains = listOf("https://knaben.xyz/thepiratebay/")

    private val resultsJsonParser = TBPResultsJsonParser(id, name, url)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(API_URL)
            append("/q.php")
            append("?q=$query")

            val categoryIndex = categoryId(category)
            append("&cat=$categoryIndex")
        }

        val responseJson = networkClient.getJson(requestUrl) ?: return emptyList()
        return resultsJsonParser.parse(responseJson)
    }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val id = detailsPageUrl.takeLastWhile { it != '=' }
        val requestUrl = "$API_URL/t.php?id=$id"

        return networkClient.getJson(requestUrl)?.let { TBPDetailsJsonParser.parse(it) }
    }

    override suspend fun getLatestTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = if (category == TorrentCategory.All) {
            "$API_URL/precompiled/data_top100_recent.json"
        } else {
            val categoryId = categoryId(category)
            "$API_URL/q.php?q=category%3A$categoryId"
        }
        val responseJson = networkClient.getJson(requestUrl) ?: return emptyList()

        return resultsJsonParser.parse(responseJson)
    }

    override suspend fun getTopTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(API_URL)
            append("/precompiled")

            if (category == TorrentCategory.All) {
                append("/data_top100_48h.json")
            } else {
                val categoryId = categoryId(category)
                append("/data_top100_48h_$categoryId.json")
            }
        }
        val responseJson = networkClient.getJson(requestUrl) ?: return emptyList()

        return resultsJsonParser.parse(responseJson)
    }

    /**
     * Returns the index of a given category.
     *
     * Visit https://thepiratebay.org/browse.php to see all the supported index.
     */
    private fun categoryId(category: TorrentCategory): Int = when (category) {
        TorrentCategory.All, TorrentCategory.Anime -> 0
        TorrentCategory.Apps -> 300
        TorrentCategory.Books -> 601
        TorrentCategory.Games -> 400
        TorrentCategory.Movies, TorrentCategory.Series -> 200
        TorrentCategory.Music -> 101
        TorrentCategory.Porn -> 500
        TorrentCategory.Other -> 600
    }

    private companion object {
        private const val API_URL = "https://apibay.org"
    }
}

private class TBPResultsJsonParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
    private val providerUrl: String,
) {
    suspend fun parse(json: JsonElement): List<TorrentItem> = withContext(Dispatchers.Default) {
        json
            .asArray()
            .map { rawArrayItem -> rawArrayItem.asObject() }
            .mapNotNull { torrentObject ->
                parseTorrentObject(torrentObject = torrentObject)
            }
    }

    /**
     * Parses the torrent object and returns [TorrentItem] if the object has a
     * expected layout, otherwise returns `null`.
     *
     * Object layout (only shown necessary fields).
     *
     *     id:                 <string>
     *     name:               <string>
     *     info_hash:          <string>
     *     leechers:           <number>
     *     seeders:            <number>
     *     size:               <bytes in string>
     *     added:              <seconds in string>
     *     category:           <seconds in string>
     */
    private fun parseTorrentObject(torrentObject: JsonObject): TorrentItem? {
        val name = torrentObject.getString("name") ?: return null
        // Yeah, this is how it returns empty results.
        if (name == "No results returned") return null

        val infoHash = torrentObject.getString("info_hash")?.lowercase()?.trim() ?: return null
        val torrentRemoteId = torrentObject.getString("id") ?: return null

        val torrentId = TorrentUtils.createTorrentId(
            providerId = providerId,
            sourceId = torrentRemoteId,
        )
        val magnetUri = TorrentUtils.createMagnetUri(infoHash)
        val detailsPageUrl = "$providerUrl/description.php?id=$torrentRemoteId"
        val size = torrentObject.getString("size")?.let(FileSizeUtils::formatBytes)
        val seeders = torrentObject.getString("seeders")?.toUIntOrNull()
        val peers = torrentObject.getString("leechers")?.toUIntOrNull()
        val uploadDate = torrentObject.getString("added")
            ?.toLongOrNull()
            ?.let(TorrentDateParser::epochSecondToInstant)
        val category = torrentObject.getString("category")
            ?.toIntOrNull()
            ?.let(::categoryFromId)

        return TorrentItem(
            id = torrentId,
            name = name,
            size = size,
            seeders = seeders,
            peers = peers,
            providerName = providerName,
            uploadDate = uploadDate,
            category = category,
            magnetUri = MagnetUriState.Available(magnetUri),
            detailsPageUrl = detailsPageUrl,
        )
    }
}

private object TBPDetailsJsonParser {
    suspend fun parse(json: JsonElement): TorrentDetails? =
        withContext(Dispatchers.Default) {
            val json = json.asObject()

            val infoHash = json.getString("info_hash")?.lowercase() ?: return@withContext null
            val name = json.getString("name") ?: return@withContext null
            val size = json.getLong("size")?.toFloat()?.let(FileSizeUtils::formatBytes)
            val seeders = json.getLong("seeders")?.toUInt()
            val peers = json.getLong("leechers")?.toUInt()
            val uploadDate = json.getLong("added")?.let(TorrentDateParser::epochSecondToInstant)
            val category = json.getLong("category")?.toInt()?.let(::categoryFromId)
            val uploader = json.getString("username")
            val description = json.getString("descr")
            val magnetUri = TorrentUtils.createMagnetUri(infoHash)

            TorrentDetails(
                infoHash = infoHash,
                name = name,
                size = size,
                seeders = seeders,
                peers = peers,
                uploadDate = uploadDate,
                category = category,
                uploader = uploader,
                magnetUri = magnetUri,
                description = description,
            )
        }
}

/** Returns the [TorrentCategory] that matches the index. */
private fun categoryFromId(id: Int): TorrentCategory = when (id) {
    // Apps
    in 300..306, 399 -> TorrentCategory.Apps
    // Books
    601 -> TorrentCategory.Books
    // Games
    in 400..408, 499 -> TorrentCategory.Games
    // Movies
    201, 202, 204, 207, 209, 210, 211 -> TorrentCategory.Movies
    // Music
    in 100..104, 199 -> TorrentCategory.Music
    // Porn
    in 500..507, 599 -> TorrentCategory.Porn
    // Series
    205, 208, 212 -> TorrentCategory.Series
    // All, Anime
    //
    // TPB doesn't have dedicated anime category instead it mostly falls
    // under the series category.
    else -> TorrentCategory.Other
}