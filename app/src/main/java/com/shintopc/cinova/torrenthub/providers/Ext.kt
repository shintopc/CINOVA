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
import com.shintopc.cinova.torrenthub.network.getString
import com.shintopc.cinova.torrenthub.network.TorrentHubHttpClient
import com.shintopc.cinova.torrenthub.providers.LatestTorrentsProvider
import com.shintopc.cinova.torrenthub.providers.MagnetUriProvider
import com.shintopc.cinova.torrenthub.providers.SearchProvider
import com.shintopc.cinova.torrenthub.model.SearchProviderId
import com.shintopc.cinova.torrenthub.providers.TopTorrentsProvider
import com.shintopc.cinova.torrenthub.providers.TorrentDetailsProvider
import com.shintopc.cinova.torrenthub.util.TorrentDateParser
import com.shintopc.cinova.torrenthub.util.TorrentUtils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

import java.security.MessageDigest

class Ext(private val networkClient: TorrentHubHttpClient) :
    SearchProvider,
    LatestTorrentsProvider,
    TopTorrentsProvider,
    MagnetUriProvider,
    TorrentDetailsProvider {
    override val id = "extdotto"
    override val name = "Ext"
    override val url = "https://ext.to"
    override val cloudflareSolverUrl = "$url/browse/?q=ubuntu"
    override val safety = SearchProviderSafety.Safe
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
    override val enabledByDefault = false
    override val isCloudflareProtected = true

    private val categoryMap = mapOf(
        TorrentCategory.Anime to 7,
        TorrentCategory.Apps to 5,
        TorrentCategory.Books to 6,
        TorrentCategory.Games to 4,
        TorrentCategory.Movies to 1,
        TorrentCategory.Music to 3,
        TorrentCategory.Other to 8,
        TorrentCategory.Porn to 10,
        TorrentCategory.Series to 2,
    )
    private val resultsPageParser = ExtResultsPageParser(id, name)
    private val detailsPageParser = ExtDetailsPageParser(networkClient)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/browse/?")

            categoryMap[category]?.let {
                append("cat=$it&")
            }
            append("q=$query")
        }
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val responseHtml = networkClient.getText(detailsPageUrl)
        return detailsPageParser.parse(html = responseHtml, pageUrl = detailsPageUrl)
    }

    override suspend fun getLatestTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/browse/")
            append("?sort=age")
            append("&order=desc")
            append("&age=4")

            if (category != TorrentCategory.All) {
                categoryMap[category]?.let { categoryId ->
                    append("&cat=$categoryId")
                }
            }
        }
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getTopTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/browse/")
            append("?sort=seeds")
            append("&order=desc")
            append("&age=4")

            if (category != TorrentCategory.All) {
                categoryMap[category]?.let { categoryId ->
                    append("&cat=$categoryId")
                }
            }
        }
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getMagnetUri(url: String): String {
        val detailsPageHtml = networkClient.getText(url)
        return detailsPageParser.getMagnetUri(detailsPageHtml)
            ?: error("Failed to retrieve magnet URI from '$url'")
    }
}

private class ExtResultsPageParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
) {
    suspend fun parse(html: String, pageUrl: String): List<TorrentItem> =
        withContext(Dispatchers.Default) {
            Jsoup.parse(html, pageUrl)
                .select(LIST_ITEM)
                .mapNotNull { async { parseListItem(it) } }
                .awaitAll()
                .filterNotNull()
        }

    /*
    private fun extractSearchPageToken(html: Document): String? {
        return html.select("script")
            .map { it.data().trim() }
            .filter { it.isNotBlank() }
            .find { it.startsWith("window.searchPageToken") }
            ?.removeSuffix("';")
            ?.takeLastWhile { it != '\'' }
    }
     */

    private fun parseListItem(listItem: Element): TorrentItem? {
        val torrentName = listItem.selectFirst(TORRENT_NAME)?.text() ?: return null
        val detailsPageUrl = listItem.selectFirst(DETAILS_PAGE_URL)?.attr("abs:href") ?: return null

        val torrentRemoteId = listItem.selectFirst(TORRENT_ID)?.attr("data-id") ?: return null
        val torrentId = TorrentUtils.createTorrentId(providerId, torrentRemoteId)

        val size = listItem.selectFirst(SIZE)?.ownText()
        val seeders = listItem.selectFirst(SEEDERS)?.ownText()?.toUIntOrNull()
        val peers = listItem.selectFirst(PEERS)?.ownText()?.toUIntOrNull()
        val uploadDate = listItem.selectFirst(UPLOAD_DATE)
            ?.attr("title")
            ?.let { TorrentDateParser.parse(date = it, format = "dd MMMM yyyy") }
        val category = listItem.selectFirst(CATEGORY)
            ?.attr("href")
            ?.removeSurrounding("/", "/")
            ?.let(ExtUtils::getCategoryFromRaw)

        return TorrentItem(
            id = torrentId,
            name = torrentName,
            size = size,
            seeders = seeders,
            peers = peers,
            uploadDate = uploadDate,
            category = category,
            providerName = providerName,
            magnetUri = MagnetUriState.RequiresFetch(detailsPageUrl),
            detailsPageUrl = detailsPageUrl,
        )
    }

    /*
    private suspend fun getMagnetUri(
        torrentId: String,
        sessionId: String?,
        pageToken: String?,
    ): String? {
        if (pageToken == null || sessionId == null) {
            return null
        }

        val timestamp = System.currentTimeMillis() / 1000
        val hmacToken = ExtUtils.computeHMAC(torrentId, timestamp, pageToken)
        return networkClient.submitForm(
            url = "https://ext.to/ajax/getSearchMagnet.php",
            formData = mapOf(
                "torrent_id" to torrentId,
                "hash" to "",
                "name" to "",
                "timestamp" to timestamp.toString(),
                "hmac" to hmacToken,
                "sessid" to sessionId,
            ),
        )
            .let(Json::parseToJsonElement)
            .asObject()
            .getString("url")
    }
     */

    private companion object {
        private const val LIST_ITEM = "table.search-table > tbody > tr"
        private const val TORRENT_NAME = "td:nth-child(1) > div:nth-child(1) > a.torrent-title-link"
        private const val SIZE = "td:nth-child(2) > div > span:nth-child(2)"
        private const val SEEDERS = "td:nth-child(5) > div > span:nth-child(2)"
        private const val PEERS = "td:nth-child(6) > div > span:nth-child(2)"
        private const val UPLOAD_DATE = "td:nth-child(4) > div > span:nth-child(2)"
        private const val CATEGORY =
            "td:nth-child(1) > div:nth-child(1) > div.related-posted > a:nth-child(2)"
        private const val TORRENT_ID = "td:nth-child(1) > div:nth-child(2) > a.search-magnet-btn"
        private const val DETAILS_PAGE_URL = TORRENT_NAME
    }
}

private class ExtDetailsPageParser(private val networkClient: TorrentHubHttpClient) {
    private companion object {
        private const val SESSION_ID = """meta[name="csrf-token"]"""
        private const val TORRENT_ID = "a.detail-magnet-link.download-btn-magnet"
        private const val DETAILS_PAGE_CARD = "div.detal-page-left-block > div.card > div.card-body"
        private const val TORRENT_NAME = "$DETAILS_PAGE_CARD .card-title"
        private const val SIZE = "$DETAILS_PAGE_CARD .content-size"
        private const val SEEDERS = "$DETAILS_PAGE_CARD #seed-counter"
        private const val PEERS = "$DETAILS_PAGE_CARD #leech-counter"
        private const val UPLOAD_DATE =
            "$DETAILS_PAGE_CARD div.detail-torrent-poster-info > span:nth-child(1)"
        private const val CATEGORY =
            "$DETAILS_PAGE_CARD div.detail-torrent-poster-info > a:nth-child(3)"
        private const val UPLOADER =
            "$DETAILS_PAGE_CARD div.detail-torrent-poster-info span.external-user"
        private const val LAST_CHECKED = "$DETAILS_PAGE_CARD span.detail-update-date > strong"
        private const val TORRENT_SLUG = "$DETAILS_PAGE_CARD a.js-dscr"
        private const val MOVIE_PLOT = "$DETAILS_PAGE_CARD div.movie-info > div.plot-block"
        private const val SERIES_PLOT = "$DETAILS_PAGE_CARD div.plot-info > div.block-plot-tv"
        private const val POSTER_URL = "$DETAILS_PAGE_CARD div.poster-block > a > img"
        private const val POSTER_URL_1 = "$DETAILS_PAGE_CARD img.detail-torrent-image"
    }

    suspend fun parse(html: String, pageUrl: String): TorrentDetails? =
        withContext(Dispatchers.Default) {
            val html = Jsoup.parse(html, pageUrl)

            val torrentId = html.selectFirst(TORRENT_ID)?.attr("data-id") ?: return@withContext null
            val sessionId = html.selectFirst(SESSION_ID)?.attr("content") ?: return@withContext null
            val pageToken = extractPageToken(html) ?: return@withContext null
            val magnetUri = fetchMagnetUri(
                torrentId = torrentId,
                sessionId = sessionId,
                pageToken = pageToken,
            ) ?: return@withContext null

            val torrentName = html.selectFirst(TORRENT_NAME)?.ownText() ?: return@withContext null
            val size = html.selectFirst(SIZE)?.ownText()?.removePrefix("Size: ")
            val seeders = html.selectFirst(SEEDERS)?.ownText()?.toUIntOrNull()
            val peers = html.selectFirst(PEERS)?.ownText()?.toUIntOrNull()
            val uploadDate = html.selectFirst(UPLOAD_DATE)
                ?.attr("title")
                ?.let { TorrentDateParser.parse(date = it, format = "dd MMMM yyyy") }
            val category = html.selectFirst(CATEGORY)
                ?.attr("href")
                ?.removeSurrounding("/")
                ?.let(ExtUtils::getCategoryFromRaw)
            val uploader = html.selectFirst(UPLOADER)?.ownText()
            val lastChecked = html.selectFirst(LAST_CHECKED)
                ?.ownText()
                ?.let(TorrentDateParser::tryParseRelative)

            val description = when (category) {
                TorrentCategory.Movies -> html.selectFirst(MOVIE_PLOT)?.ownText()
                TorrentCategory.Series -> html.selectFirst(SERIES_PLOT)?.ownText()
                else -> {
                    html.selectFirst(TORRENT_SLUG)
                        ?.attr("data-code")
                        ?.let { getDescription(torrentId = torrentId, torrentSlug = it) }
                }
            }
            val posterUrl = (html.selectFirst(POSTER_URL) ?: html.selectFirst(POSTER_URL_1))
                ?.attr("abs:src")
                ?.takeIf { !it.endsWith("no-torrent-image.png") }

            TorrentDetails(
                infoHash = TorrentUtils.getInfoHashFromMagnetUri(magnetUri),
                magnetUri = magnetUri,
                name = torrentName,
                size = size,
                seeders = seeders,
                peers = peers,
                uploadDate = uploadDate,
                category = category,
                uploader = uploader,
                lastChecked = lastChecked,
                description = description,
                posterUrl = posterUrl,
            )
        }

    private fun extractPageToken(html: Document): String? {
        return html.select("script")
            .mapNotNull { it.data().trim().lines().firstOrNull() }
            .find { it.startsWith("window.pageToken") }
            ?.removeSuffix("';")
            ?.takeLastWhile { it != '\'' }
    }

    suspend fun getMagnetUri(detailsPageHtml: String): String? =
        withContext(Dispatchers.Default) {
            val detailsPageDom = Jsoup.parse(detailsPageHtml)

            val torrentId = detailsPageDom.selectFirst(TORRENT_ID)
                ?.attr("data-id")
                ?: return@withContext null
            val sessionId = detailsPageDom.selectFirst(SESSION_ID)
                ?.attr("content")
                ?: return@withContext null
            val pageToken = detailsPageDom.select("script")
                .mapNotNull { it.data().trim().lines().firstOrNull() }
                .find { it.startsWith("window.pageToken") }
                ?.removeSuffix("';")
                ?.takeLastWhile { it != '\'' }
                ?: return@withContext null

            fetchMagnetUri(torrentId, sessionId, pageToken)
        }

    private suspend fun fetchMagnetUri(
        torrentId: String,
        sessionId: String,
        pageToken: String,
    ): String? {
        val timestamp = System.currentTimeMillis() / 1000
        val hmacToken = ExtUtils.computeHMAC(torrentId, timestamp, pageToken)

        return networkClient.submitForm(
            url = "https://ext.to/ajax/getTorrentMagnet.php",
            formData = mapOf(
                "torrent_id" to torrentId,
                "download_type" to "magnet",
                "timestamp" to timestamp.toString(),
                "hmac" to hmacToken,
                "sessid" to sessionId,
            ),
        )
            .let(Json::parseToJsonElement)
            .asObject()
            .getString("url")
    }

    private suspend fun getDescription(torrentId: String, torrentSlug: String): String? {
        return networkClient.getJson(
            url = "https://ext.to/ajax/torrentDescription.php?id=$torrentId&code=$torrentSlug",
            headers = mapOf("x-requested-with" to "XMLHttpRequest"),
        )
            ?.also { println(it) }
            ?.asObject()
            ?.getString("data")
    }
}

private object ExtUtils {
    fun computeHMAC(torrentId: String, timestamp: Long, pageToken: String): String {
        val data = "$torrentId|$timestamp|$pageToken".toByteArray()
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest(data)

        return hashBytes.toHexString()
    }

    fun getCategoryFromRaw(raw: String) = when (raw) {
        "anime" -> TorrentCategory.Anime
        "applications" -> TorrentCategory.Apps
        "books" -> TorrentCategory.Books
        "games" -> TorrentCategory.Games
        "movies" -> TorrentCategory.Movies
        "music" -> TorrentCategory.Music
        "other" -> TorrentCategory.Other
        "tv" -> TorrentCategory.Series
        "xxx" -> TorrentCategory.Porn
        else -> TorrentCategory.Other
    }
}