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
import kotlinx.coroutines.withContext

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

class Torrentz(private val networkClient: TorrentHubHttpClient) :
    SearchProvider,
    LatestTorrentsProvider,
    TopTorrentsProvider,
    MagnetUriProvider,
    TorrentDetailsProvider {
    override val id = "torrentz"
    override val name = "Torrentz"
    override val url = "https://torrentz2.nz"
    override val supportedCategories = setOf(
        TorrentCategory.Other,
        TorrentCategory.Movies,
        TorrentCategory.Series,
        TorrentCategory.Anime,
        TorrentCategory.Apps,
        TorrentCategory.Games,
        TorrentCategory.Music,
        TorrentCategory.Books,
        TorrentCategory.Porn,
    )
    override val safety = SearchProviderSafety.Safe
    override val enabledByDefault = false

    private val categoryMap = mapOf(
        TorrentCategory.Other to 1,
        TorrentCategory.Movies to 2,
        TorrentCategory.Series to 3,
        TorrentCategory.Anime to 4,
        TorrentCategory.Apps to 5,
        TorrentCategory.Games to 6,
        TorrentCategory.Music to 7,
        TorrentCategory.Books to 9,
        TorrentCategory.Porn to 10,
    )
    private val resultsPageParser = TorrentzResultsPageParser(id, name)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/search")
            append("?q=$query")

            if (category != TorrentCategory.All) {
                categoryMap[category]?.let { categoryId ->
                    append("&category=$categoryId")
                }
            }
        }
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getLatestTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/latest")

            if (category != TorrentCategory.All) {
                categoryMap[category]?.let { categoryId ->
                    append("?category=$categoryId")
                }
            }
        }
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getTopTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/trending")

            if (category != TorrentCategory.All) {
                categoryMap[category]?.let { categoryId ->
                    append("?category=$categoryId")
                }
            }
        }
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getMagnetUri(url: String): String {
        val detailsPageHtml = networkClient.getText(url)
        return TorrentzDetailsPageParser.extractMagnetUri(detailsPageHtml)
            ?: error("Failed to retrieve magnet URI from '$url'")
    }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val responseHtml = networkClient.getText(detailsPageUrl)
        return TorrentzDetailsPageParser.parse(html = responseHtml, pageUrl = detailsPageUrl)
    }
}

private class TorrentzResultsPageParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
) {
    private companion object {
        private const val LIST_ITEM = "div.results > dl"
        private const val TORRENT_NAME = "dt > a"
        private const val SIZE = "dd > span.s"
        private const val SEEDERS = "dd > span.u"
        private const val PEERS = "dd > span.d"
        private const val UPLOAD_DATE = "dd > span.a > span"
        private const val CATEGORY = "dt"
        private const val DETAILS_PAGE_URL = "dt > a"
    }

    suspend fun parse(html: String, pageUrl: String): List<TorrentItem> =
        withContext(Dispatchers.Default) {
            Jsoup.parse(html, pageUrl)
                .select(LIST_ITEM)
                .mapNotNull(::parseListItem)
        }

    private fun parseListItem(listItem: Element): TorrentItem? {
        val detailsPageUrl = listItem.selectFirst(DETAILS_PAGE_URL)?.attr("abs:href") ?: return null
        val name = listItem.selectFirst(TORRENT_NAME)?.ownText() ?: return null

        val torrentRemoteId = detailsPageUrl.takeLastWhile { it != '/' }
        val torrentId = TorrentUtils.createTorrentId(
            providerId = providerId,
            sourceId = torrentRemoteId,
        )

        val size = listItem.selectFirst(SIZE)?.ownText()
        val seeders = listItem.selectFirst(SEEDERS)?.ownText()?.toUIntOrNull()
        val peers = listItem.selectFirst(PEERS)?.ownText()?.toUIntOrNull()
        val uploadDate = listItem.selectFirst(UPLOAD_DATE)
            ?.attr("title")
            ?.let { rawDate ->
                runCatching {
                    TorrentDateParser.parseIso(rawDate)
                }.recoverCatching {
                    rawDate
                        .dropLastWhile { it != '(' }
                        .dropLast(2)
                        .dropLastWhile { !it.isWhitespace() }
                        .trim()
                        .let {
                            TorrentDateParser.parse(date = it, format = "E MMM dd yyyy HH:mm:ss")
                        }
                }.getOrNull()
            }
        val category = listItem.selectFirst(CATEGORY)
            ?.ownText()
            ?.trim()
            ?.removePrefix("» ")
            ?.let(::categoryFromRaw)

        return TorrentItem(
            id = torrentId,
            name = name,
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

    private fun categoryFromRaw(raw: String): TorrentCategory = when {
        raw.startsWith("Anime") -> TorrentCategory.Anime
        raw.startsWith("Other") -> TorrentCategory.Other
        raw.startsWith("Softwares") -> TorrentCategory.Apps
        raw.startsWith("Music") -> TorrentCategory.Music
        raw.startsWith("Games") -> TorrentCategory.Games
        raw == "Movies" -> TorrentCategory.Movies
        raw == "TV" -> TorrentCategory.Series
        else -> TorrentCategory.Other
    }
}

private object TorrentzDetailsPageParser {
    private const val TORRENT_NAME = "div.download > h2"
    private const val SIZE_LABEL = "td:containsOwn(Size)"
    private const val SEEDERS_LABEL = "td:containsOwn(Seeds)"
    private const val PEERS_LABEL = "td:containsOwn(Leechers)"
    private const val UPLOAD_DATE_LABEL = "td:containsOwn(Added)"
    private const val CATEGORY_ID = "div.download > p:last-child > a"
    private const val MAGNET_URI = """div.download a[href^="magnet:?"]"""
    private const val FILE_DOWNLOAD_LINK = """div.download a[href^="/dowload/torrent/"]"""

    suspend fun parse(html: String, pageUrl: String): TorrentDetails? =
        withContext(Dispatchers.Default) {
            val html = Jsoup.parse(html, pageUrl)
            val magnetUri = html.selectFirst(MAGNET_URI)?.attr("href") ?: return@withContext null
            val torrentName = html.selectFirst(TORRENT_NAME)?.ownText() ?: return@withContext null
            val size = html.selectFirst(SIZE_LABEL)?.nextElementSibling()?.ownText()
            val seeders = html.selectFirst(SEEDERS_LABEL)
                ?.nextElementSibling()
                ?.ownText()
                ?.toUIntOrNull()
            val peers = html.selectFirst(PEERS_LABEL)
                ?.nextElementSibling()
                ?.ownText()
                ?.toUIntOrNull()
            val uploadDate = html.selectFirst(UPLOAD_DATE_LABEL)
                ?.nextElementSibling()
                ?.ownText()
                ?.let { TorrentDateParser.parse(date = it, format = "M/d/yyyy") }
            val category = html.selectFirst(CATEGORY_ID)
                ?.attr("href")
                ?.takeLastWhile { it != '=' }
                ?.toIntOrNull()
                ?.let(::categoryFromId)
            val fileDownloadLink = html.selectFirst(FILE_DOWNLOAD_LINK)?.attr("abs:href")

            TorrentDetails(
                infoHash = TorrentUtils.getInfoHashFromMagnetUri(magnetUri),
                name = torrentName,
                size = size,
                seeders = seeders,
                peers = peers,
                uploadDate = uploadDate,
                category = category,
                magnetUri = magnetUri,
                fileDownloadLink = fileDownloadLink,
            )
        }

    private fun categoryFromId(id: Int): TorrentCategory = when (id) {
        1 -> TorrentCategory.Other
        2 -> TorrentCategory.Movies
        3 -> TorrentCategory.Series
        4 -> TorrentCategory.Anime
        5 -> TorrentCategory.Apps
        6 -> TorrentCategory.Games
        7 -> TorrentCategory.Music
        9 -> TorrentCategory.Books
        10 -> TorrentCategory.Porn
        else -> TorrentCategory.Other
    }

    suspend fun extractMagnetUri(detailsPageHtml: String): String? =
        withContext(Dispatchers.Default) {
            Jsoup.parse(detailsPageHtml).selectFirst(MAGNET_URI)?.attr("href")
        }
}