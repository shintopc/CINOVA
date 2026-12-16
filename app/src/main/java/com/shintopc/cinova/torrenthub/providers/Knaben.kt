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
import com.shintopc.cinova.torrenthub.providers.LatestTorrentsProvider
import com.shintopc.cinova.torrenthub.providers.SearchProvider
import com.shintopc.cinova.torrenthub.model.SearchProviderId
import com.shintopc.cinova.torrenthub.providers.TopTorrentsProvider
import com.shintopc.cinova.torrenthub.util.FileSizeUtils
import com.shintopc.cinova.torrenthub.util.TorrentDateParser
import com.shintopc.cinova.torrenthub.util.TorrentUtils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonArray

/**
 * Provider implementation using the official [Knaben API](https://knaben.org/api/v1).
 * Returns magnet-based torrents.
 */
class Knaben(private val networkClient: TorrentHubHttpClient) :
    SearchProvider,
    LatestTorrentsProvider,
    TopTorrentsProvider {
    override val id = "knaben"
    override val name = "Knaben"
    override val url = "https://knaben.org"
    override val supportedCategories = setOf(
        TorrentCategory.Anime,
        TorrentCategory.Apps,
        TorrentCategory.Books,
        TorrentCategory.Games,
        TorrentCategory.Movies,
        TorrentCategory.Music,
        TorrentCategory.Other,
        TorrentCategory.Porn,
        TorrentCategory.Series,
    )
    override val safety = SearchProviderSafety.Safe
    override val enabledByDefault = true

    private val resultsJsonParser = KnabenResultsJsonParser(id, name)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val requestBody = buildRequestJson(
            query = query,
            category = category,
            orderBy = "seeders",
        )
        val responseJson = networkClient.postJson(
            url = "$API_URL/v1",
            payload = requestBody,
        ) ?: return emptyList()

        return resultsJsonParser.parse(responseJson)
    }

    override suspend fun getLatestTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestBody = buildRequestJson(query = null, category = category, orderBy = "date")
        val responseJson = networkClient.postJson(url = "$API_URL/v1", payload = requestBody)
            ?: return emptyList()

        return resultsJsonParser.parse(responseJson)
    }

    override suspend fun getTopTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestBody = buildRequestJson(query = null, category = category, orderBy = "seeders")
        val responseJson = networkClient.postJson(url = "$API_URL/v1", payload = requestBody)
            ?: return emptyList()

        return resultsJsonParser.parse(responseJson)
    }

    /** Builds the API request payload. */
    private fun buildRequestJson(query: String?, category: TorrentCategory, orderBy: String): JsonObject {
        return buildJsonObject {
            query?.let { put("query", JsonPrimitive(it)) }

            put("size", JsonPrimitive(300))
            put("order_by", JsonPrimitive(orderBy))
            put("order_direction", JsonPrimitive("desc"))
            put("hide_unsafe", JsonPrimitive(true))
            put("hide_xxx", JsonPrimitive(false)) // TODO: NSFW can be implemented here

            val categoryIds = getKnabenCategoryIds(category = category)
            if (categoryIds.isNotEmpty()) {
                putJsonArray("categories") {
                    categoryIds.forEach { add(JsonPrimitive(it)) }
                }
            }
        }
    }

    /**
     * Maps the internal [TorrentCategory] enum to a list of Knaben category IDs.
     */
    private fun getKnabenCategoryIds(category: TorrentCategory): List<Int> = when (category) {
        TorrentCategory.All -> listOf()
        TorrentCategory.Music -> listOf(1000000)
        TorrentCategory.Series -> listOf(2000000)
        TorrentCategory.Movies -> listOf(3000000)
        TorrentCategory.Apps -> listOf(4000000)
        TorrentCategory.Porn -> listOf(5000000)
        TorrentCategory.Anime -> listOf(6000000)
        TorrentCategory.Games -> listOf(7000000)
        TorrentCategory.Books -> listOf(9000000)
        TorrentCategory.Other -> listOf(10000000)
    }

    private companion object {
        private const val API_URL = "https://api.knaben.org"
    }
}

private class KnabenResultsJsonParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
) {
    suspend fun parse(json: JsonElement): List<TorrentItem> = withContext(Dispatchers.Default) {
        json.asObject()
            .getArray("hits")
            ?.map { it.asObject() }
            ?.mapNotNull(::parseTorrentObject)
            .orEmpty()
    }

    /**
     * Parses a single result entry into a [TorrentItem].
     *
     * Example structure:
     * - "title": "Some TorrentItem"
     * - "hash": "ABCDEF..."
     * - "magnetUrl": "magnet:?..."
     * - "bytes": 123456
     * - "seeders": 10
     * - "peers": 20
     * - "date": "2025-06-11T06:13:57+00:00"
     */
    private fun parseTorrentObject(obj: JsonObject): TorrentItem? {
        val name = obj.getString("title") ?: return null
        val magnetUri = obj.getString("magnetUrl") ?: return null

        val torrentRemoteId = obj.getString("id")
        val torrentId = TorrentUtils.createTorrentId(
            providerId = providerId,
            sourceId = torrentRemoteId ?: TorrentUtils.getInfoHashFromMagnetUri(magnetUri),
        )

        val size = obj.getLong("bytes")?.toFloat()?.let(FileSizeUtils::formatBytes)
        val seeders = obj.getUInt("seeders")
        val peers = obj.getUInt("peers")
        val uploadDate = obj.getString("date")?.let(TorrentDateParser::parseIso)
        val descriptionPageUrl = obj.getString("details")
        val category = extractCategory(obj)

        return TorrentItem(
            id = torrentId,
            name = name,
            size = size,
            seeders = seeders,
            peers = peers,
            providerName = providerName,
            uploadDate = uploadDate,
            detailsPageUrl = descriptionPageUrl,
            magnetUri = MagnetUriState.Available(magnetUri),
            category = category,
        )
    }

    /**
     * Attempts to infer the [TorrentCategory] from Knaben's numeric `categoryId` list.
     *
     * Knaben returns a list of numeric category IDs for each torrent result.
     * These IDs follow a specific pattern:
     * - Music       → 1000000
     * - Series      → 2000000
     * - Movies      → 3000000
     * - Apps        → 4000000
     * - Porn        → 5000000
     * - Anime       → 6000000
     * - Games       → 7000000
     * - Books       → 9000000
     * - Other       → 10000000
     *
     * Note: Simply using the first digit of the ID (e.g., '1') to determine the category
     * is **not reliable**, because both Music (`1000000`) and Other (`10000000`) start with '1'.
     * Therefore, this function uses numeric range matching to accurately determine the category.
     *
     * If multiple IDs are present, the one with the smallest value is used as the most specific.
     *
     * @param obj The JSON object representing the torrent result.
     * @return The inferred [TorrentCategory], or [TorrentCategory.All] if unable to classify.
     */
    private fun extractCategory(obj: JsonObject): TorrentCategory {
        val categoryIds = obj.getArray("categoryId") ?: return TorrentCategory.All

        // Use the smallest (most specific) categoryId for classification
        val firstId = categoryIds
            .mapNotNull { it.toString().toLongOrNull() }
            .minOrNull() ?: return TorrentCategory.All

        return when (firstId) {
            in 1000000L..1999999L -> TorrentCategory.Music
            in 2000000L..2999999L -> TorrentCategory.Series
            in 3000000L..3999999L -> TorrentCategory.Movies
            in 4000000L..4999999L -> TorrentCategory.Apps
            in 5000000L..5999999L -> TorrentCategory.Porn
            in 6000000L..6999999L -> TorrentCategory.Anime
            in 7000000L..7999999L -> TorrentCategory.Games
            in 9000000L..9999999L -> TorrentCategory.Books
            in 10000000L..10999999L -> TorrentCategory.Other
            else -> TorrentCategory.All
        }
    }
}