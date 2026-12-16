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

class AniRena(private val networkClient: TorrentHubHttpClient) :
    SearchProvider,
    LatestTorrentsProvider,
    TopTorrentsProvider,
    MagnetUriProvider,
    TorrentDetailsProvider {
    override val id = "anirena"
    override val name = "AniRena"
    override val url = "https://anirena.com"
    override val supportedCategories = setOf(
        TorrentCategory.Anime,
        TorrentCategory.Apps,
        TorrentCategory.Books,
        TorrentCategory.Music,
        TorrentCategory.Porn,
        TorrentCategory.Series,
        TorrentCategory.Other,
    )
    override val safety = SearchProviderSafety.Safe
    override val enabledByDefault = false

    private val categoryMap = mapOf(
        TorrentCategory.Anime to "anime",
        TorrentCategory.Apps to "software",
        TorrentCategory.Books to "manga",
        TorrentCategory.Music to "audio",
        TorrentCategory.Porn to "hentai",
        TorrentCategory.Series to "live",
        TorrentCategory.Other to "other"
    )
    private val resultsPageParser = AniRenaResultsPageParser(id, name)
    private val detailsPageParser = AniRenaDetailsPageParser(networkClient)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("?q=$query")
            append("&page=1")

            if (category != TorrentCategory.All) {
                categoryMap[category]?.let { append("&cat=$it") }
            }
        }
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getLatestTorrents(category: TorrentCategory): List<TorrentItem> {
        val responseHtml = networkClient.getText(url)
        return resultsPageParser.parse(html = responseHtml, pageUrl = url)
    }

    override suspend fun getTopTorrents(category: TorrentCategory): List<TorrentItem> {
        return getLatestTorrents(category)
    }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val responseHtml = networkClient.getText(detailsPageUrl)
        return detailsPageParser.parse(html = responseHtml, pageUrl = detailsPageUrl)
    }

    override suspend fun getMagnetUri(url: String): String {
        return networkClient.getRedirectLocation(url)
            ?: error("Failed to retrieve magnet URI from '$url'")
    }
}

private class AniRenaResultsPageParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
) {
    suspend fun parse(html: String, pageUrl: String): List<TorrentItem> =
        withContext(Dispatchers.Default) {
            Jsoup.parse(html, pageUrl)
                .select(LIST_ITEM)
                .mapNotNull(::parseListItem)
        }

    private fun parseListItem(listItem: Element): TorrentItem? {
        val torrentName = listItem.selectFirst(TORRENT_NAME)?.ownText() ?: return null
        val magnetUriSourceUrl = listItem.selectFirst(MAGNET_URI_SRC_URL)
            ?.attr("abs:href")
            ?: return null
//        val magnetUri = getMagnetUri(magnetUriSourceUrl, networkClient) ?: return null

        val torrentRemoteId = listItem.selectFirst(TORRENT_ID)
            ?.attr("data-torrent-id")
            ?: magnetUriSourceUrl.removeSurrounding("/torrrents/", "/magnet")
        val torrentId = TorrentUtils.createTorrentId(
            providerId = providerId,
            sourceId = torrentRemoteId,
        )

        val size = listItem.selectFirst(SIZE)?.ownText()
        val seeders = listItem.selectFirst(SEEDERS)?.ownText()?.toUIntOrNull()
        val peers = listItem.selectFirst(PEERS)?.ownText()?.toUIntOrNull()
        val uploadDate = listItem.attr("data-created-ts")
            .takeIf { it.isNotBlank() }
            ?.toLongOrNull()
            ?.let(TorrentDateParser::epochSecondToInstant)
        val category = listItem.selectFirst(CATEGORY)
            ?.attr("title")
            ?.takeIf { it.isNotBlank() }
            ?.takeWhile { it != '/' }
            ?.trim()
            ?.let(::getCategoryFromRawString)
        val fileDownloadLink = listItem.selectFirst(FILE_DOWNLOAD_LINK)?.attr("abs:href")
        val detailsPageUrl = listItem.selectFirst(DETAILS_PAGE_URL)?.attr("abs:href")

        return TorrentItem(
            id = torrentId,
            name = torrentName,
            size = size,
            seeders = seeders,
            peers = peers,
            uploadDate = uploadDate,
            category = category,
            providerName = providerName,
            magnetUri = MagnetUriState.RequiresFetch(magnetUriSourceUrl),
            fileDownloadLink = fileDownloadLink,
            detailsPageUrl = detailsPageUrl,
        )
    }

    private companion object {
        private const val LIST_ITEM = "table.tl-table > tbody > tr"
        private const val TORRENT_NAME = "td.col-name > div.tl-name-wrap > a.tl-torrent-name"
        private const val TORRENT_ID = TORRENT_NAME
        private const val SIZE = "td.col-size"
        private const val SEEDERS = "td.col-se > span.tl-se"
        private const val PEERS = "td.col-le > span.tl-le"
        private const val CATEGORY = "td.col-cat"
        private const val MAGNET_URI_SRC_URL = "td.col-actions > div.tl-actions > a:nth-child(1)"
        private const val FILE_DOWNLOAD_LINK = "td.col-actions > div.tl-actions > a:nth-child(2)"
        private const val DETAILS_PAGE_URL = TORRENT_NAME
    }
}

private class AniRenaDetailsPageParser(private val networkClient: TorrentHubHttpClient) {
    private companion object {
        private const val INFO_HASH = "code.td-ov-stat-hash"
        private const val TORRENT_NAME = "h1.td-title"
        private const val SIZE =
            "div.td-ov-stats > div.td-ov-stat:nth-child(4) > div.td-ov-stat-num"
        private const val SEEDERS = "div.td-ov-stats > div.td-ov-stat--se > div.td-ov-stat-num"
        private const val PEERS = "div.td-ov-stats > div.td-ov-stat--le > div.td-ov-stat-num"
        private const val UPLOAD_DATE = "div.td-ov-meta > div.td-ov-meta-val:nth-child(6) > span"
        private const val CATEGORY = "div.td-ov-meta-val:nth-child(2) a.td-cat-name.td-cat-link"
        private const val UPLOADER = "div.td-ov-meta > div.td-ov-meta-val:nth-child(4)"
        private const val MAGNET_URI = "div.td-actions > a:nth-child(1)"
        private const val FILE_DOWNLOAD_LINK = "div.td-actions > a:nth-child(2)"
        private const val DESCRIPTION = "script#td-description-raw"
        private const val POSTER_URL = "div.td-anime-poster > img"
    }

    suspend fun parse(html: String, pageUrl: String): TorrentDetails? =
        withContext(Dispatchers.Default) {
            val html = Jsoup.parse(html, pageUrl)

            val infoHash = html.selectFirst(INFO_HASH)
                ?.ownText()
                ?.lowercase()
                ?: return@withContext null
            val torrentName = html.selectFirst(TORRENT_NAME)?.text() ?: return@withContext null
            val size = html.selectFirst(SIZE)?.ownText()
            val seeders = html.selectFirst(SEEDERS)?.ownText()?.toUIntOrNull()
            val peers = html.selectFirst(PEERS)?.ownText()?.toUIntOrNull()
            val uploadDate = html.selectFirst(UPLOAD_DATE)
                ?.attr("data-utc")
                ?.let { TorrentDateParser.parse(date = it, format = "yyyy-MM-dd HH:mm") }
            val category = html.selectFirst(CATEGORY)
                ?.ownText()
                ?.let(::getCategoryFromRawString)
            val uploader = html.selectFirst(UPLOADER)?.ownText()
            val magnetUri = html.selectFirst(MAGNET_URI)
                ?.attr("abs:href")
                ?.let { getMagnetUri(it, networkClient) }
                ?: TorrentUtils.createMagnetUri(infoHash)
            val fileDownloadLink = html.selectFirst(FILE_DOWNLOAD_LINK)?.attr("abs:href")
            val description = html.selectFirst(DESCRIPTION)?.data()?.removeSurrounding("\"")
            val posterUrl = html.selectFirst(POSTER_URL)?.attr("abs:src")

            TorrentDetails(
                infoHash = infoHash,
                name = torrentName,
                size = size,
                seeders = seeders,
                peers = peers,
                uploadDate = uploadDate,
                category = category,
                uploader = uploader,
                magnetUri = magnetUri,
                fileDownloadLink = fileDownloadLink,
                description = description,
                posterUrl = posterUrl,
            )
        }
}

private suspend fun getMagnetUri(sourceUrl: String, networkClient: TorrentHubHttpClient): String? {
    return networkClient.getRedirectLocation(sourceUrl)
}

private fun getCategoryFromRawString(raw: String) = when (raw) {
    "Anime" -> TorrentCategory.Anime
    "Manga" -> TorrentCategory.Books
    "Audio" -> TorrentCategory.Music
    "Literature" -> TorrentCategory.Books
    "Live Action" -> TorrentCategory.Series
    "Software" -> TorrentCategory.Apps
    "Hentai" -> TorrentCategory.Porn
    "Other" -> TorrentCategory.Other
    else -> TorrentCategory.Other
}