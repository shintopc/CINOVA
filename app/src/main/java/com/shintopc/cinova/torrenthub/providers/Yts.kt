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
import com.shintopc.cinova.torrenthub.network.getUInt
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

class Yts(private val networkClient: TorrentHubHttpClient) :
    SearchProvider,
    LatestTorrentsProvider,
    TopTorrentsProvider,
    TorrentDetailsProvider {
    override val id = "ytsmx"
    override val name = "Yts"
    override val url = "https://yts.bz"
    override val supportedCategories = setOf(TorrentCategory.Movies)
    override val safety = SearchProviderSafety.Safe
    override val enabledByDefault = true

    private val resultsJsonParser = YtsResultsJsonParser(id, name)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(API_BASE_URL)
            append("/list_movies.json")
            append("?query_term=$query")
            append("&limit=50")
        }
        val responseJson = networkClient.getJson(url = requestUrl) ?: return emptyList()

        return resultsJsonParser.parse(responseJson)
    }

    override suspend fun getLatestTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = "$API_BASE_URL/list_movies.json"
        val responseJson = networkClient.getJson(requestUrl) ?: return emptyList()

        return resultsJsonParser.parse(responseJson)
    }

    override suspend fun getTopTorrents(category: TorrentCategory): List<TorrentItem> {
        // Using this url doesn't work. For some reason the server ignores the
        // 'sort_by' param.
        // https://movies-api.accel.li/api/v2/list_movies.json&sort_by=seeds
        return getLatestTorrents(category)
    }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val (movieId, infoHash) = detailsPageUrl.takeLastWhile { it != '?' }
            .split("&", limit = 2)
            .let { (movieId, infoHash) ->
                Pair(
                    movieId.removePrefix("movieid="),
                    infoHash.removePrefix("infohash="),
                )
            }
        val requestUrl = "$API_BASE_URL/movie_details.json?movie_id=$movieId&with_images=true"
        val responseJson = networkClient.getJson(requestUrl) ?: return null

        return YtsDetailsJsonParser.parse(json = responseJson, torrentInfoHash = infoHash)
    }

    private companion object {
        private const val API_BASE_URL = "https://movies-api.accel.li/api/v2"
    }
}

private class YtsResultsJsonParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
) {
    suspend fun parse(json: JsonElement): List<TorrentItem> = withContext(Dispatchers.Default) {
        json.asObject()
            .getObject("data")
            ?.getArray("movies")
            ?.map { item -> item.asObject() }
            ?.flatMap(::parseMovieObject)
            .orEmpty()
    }

    /**
     * Parses the movie object and returns it [TorrentItem]s.
     *
     * Object layout (only shown necessary fields):
     *
     *    url:        <string>
     *    title_long: <string>
     *    torrents:   <array of torrent object>
     *    ...
     *
     * @see [parseTorrentObject]
     */
    private fun parseMovieObject(movieObject: JsonObject): List<TorrentItem> {
        val movieId = movieObject.getLong("id") ?: return emptyList()
        val movieTitle = movieObject.getString("title_long") ?: return emptyList()
        val detailsPageUrl = movieObject.getString("url")

        return movieObject.getArray("torrents")
            ?.mapNotNull {
                parseTorrentObject(
                    torrentObject = it.asObject(),
                    movieId = movieId,
                    movieTitle = movieTitle,
                    detailsPageUrl = detailsPageUrl,
                )
            }
            .orEmpty()
    }

    /**
     * Parses the torrent object and returns [TorrentItem] if the object has a
     * expected layout, otherwise returns `null`.
     *
     * Object layout (only shown necessary fields).
     *
     *     hash:               <info hash>
     *     quality:            <e.g. 720p>
     *     type:               <e.g. bluray>
     *     video_codec:        <e.g. x264>
     *     seeds:              <number>
     *     peers:              <number>
     *     size_bytes:         <number>
     *     date_uploaded_unix: <number>
     *
     * The given `movieTitle` and fields `quality`, `type` and `video_codec`
     * are used to construct a torrent name. Something like:
     *
     *     Day of the Fight (1951) [720p] [bluray] [x264]
     */
    private fun parseTorrentObject(
        torrentObject: JsonObject,
        movieId: Long,
        movieTitle: String,
        detailsPageUrl: String?,
    ): TorrentItem? {
        val infoHash = torrentObject.getString("hash")?.lowercase() ?: return null
        val torrentId = TorrentUtils.createTorrentId(providerId, infoHash)
        val magnetUri = TorrentUtils.createMagnetUri(infoHash)
        val quality = torrentObject.getString("quality") ?: "-"
        val type = torrentObject.getString("type") ?: "-"
        val codec = torrentObject.getString("video_codec") ?: "-"
        val name = "$movieTitle [$quality] [$type] [$codec]"

        val size = torrentObject.getString("size")
        val seeders = torrentObject.getUInt("seeds")
        val peers = torrentObject.getUInt("peers")
        val uploadDate = torrentObject
            .getLong("date_uploaded_unix")
            ?.let(TorrentDateParser::epochSecondToInstant)
        val detailsPageUrl = detailsPageUrl?.let { "$it?movieid=$movieId&infohash=$infoHash" }

        return TorrentItem(
            id = torrentId,
            name = name,
            size = size,
            seeders = seeders,
            peers = peers,
            providerName = providerName,
            uploadDate = uploadDate,
            category = TorrentCategory.Movies,
            magnetUri = MagnetUriState.Available(magnetUri),
            detailsPageUrl = detailsPageUrl,
        )
    }
}

private object YtsDetailsJsonParser {
    suspend fun parse(json: JsonElement, torrentInfoHash: String): TorrentDetails? =
        withContext(Dispatchers.Default) {
            val movieObject = json.asObject()
                .getObject("data")
                ?.getObject("movie")
                ?: return@withContext null
            val torrentObject = movieObject.getArray("torrents")
                ?.map { it.asObject() }
                ?.find { it.getString("hash")?.lowercase() == torrentInfoHash }
                ?: return@withContext null

            val movieTitle = movieObject.getString("title_long") ?: return@withContext null
            val description = movieObject.getString("description_full")
            val posterUrl = movieObject.getString("medium_cover_image")
            val screenshotUrls = listOfNotNull(
                movieObject.getString("medium_screenshot_image1"),
                movieObject.getString("medium_screenshot_image2"),
                movieObject.getString("medium_screenshot_image3"),
            )

            val size = torrentObject.getLong("size_bytes")
                ?.toFloat()
                ?.let(FileSizeUtils::formatBytes)
            val seeders = torrentObject.getUInt("seeds")
            val peers = torrentObject.getUInt("peers")
            val uploadDate = torrentObject.getLong("date_uploaded_unix")
                ?.let(TorrentDateParser::epochSecondToInstant)
            val magnetUri = TorrentUtils.createMagnetUri(torrentInfoHash)
            val fileDownloadLink = torrentObject.getString("url")

            val quality = torrentObject.getString("quality") ?: "-"
            val type = torrentObject.getString("type") ?: "-"
            val codec = torrentObject.getString("video_codec") ?: "-"
            val torrentName = "$movieTitle [$quality] [$type] [$codec]"

            TorrentDetails(
                infoHash = torrentInfoHash,
                name = torrentName,
                size = size,
                seeders = seeders,
                peers = peers,
                uploadDate = uploadDate,
                category = TorrentCategory.Movies,
                magnetUri = magnetUri,
                fileDownloadLink = fileDownloadLink,
                description = description,
                posterUrl = posterUrl,
                screenshotUrls = screenshotUrls,
            )
        }
}