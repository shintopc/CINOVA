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
import com.shintopc.cinova.torrenthub.util.FileSizeUtils
import com.shintopc.cinova.torrenthub.util.TorrentDateParser
import com.shintopc.cinova.torrenthub.util.TorrentUtils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

class Torrent9(private val networkClient: TorrentHubHttpClient) :
    SearchProvider,
    LatestTorrentsProvider,
    TopTorrentsProvider,
    MagnetUriProvider,
    TorrentDetailsProvider {
    override val id = "torrent9"
    override val name = "Torrent9"
    override val url = "https://www6.torrent9.to"
    override val supportedCategories = setOf(
        TorrentCategory.Apps,
        TorrentCategory.Books,
        TorrentCategory.Games,
        TorrentCategory.Movies,
        TorrentCategory.Music,
        TorrentCategory.Series,
    )
    override val safety = SearchProviderSafety.Safe
    override val enabledByDefault = false

    private val categoryMap = mapOf(
        TorrentCategory.Apps to "logiciels",
        TorrentCategory.Books to "ebook",
        TorrentCategory.Games to "jeux-pc",
        TorrentCategory.Movies to "films",
        TorrentCategory.Music to "musique",
        TorrentCategory.Series to "series",
    )
    private val resultsPageParser = Torrent9ResultsPageParser(id, name)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/search_torrent")
            categoryMap[category]?.let { append("/$it") }
            append("/$query.html")
        }
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val responseHtml = networkClient.getText(detailsPageUrl)
        return Torrent9DetailsPageParser.parse(html = responseHtml, pageUrl = detailsPageUrl)
    }

    override suspend fun getLatestTorrents(category: TorrentCategory): List<TorrentItem> {
        val categorySlug = categoryMap[category] ?: return emptyList()
        val requestUrl = "$url/torrents_$categorySlug.html"
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getTopTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = "$url/top_torrent.html"
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getMagnetUri(url: String): String {
        val detailsPageHtml = networkClient.getText(url)
        return Torrent9DetailsPageParser.extractMagnetUri(detailsPageHtml)
            ?: error("Failed to retrieve magnet URI from '$url'")
    }
}

private class Torrent9ResultsPageParser(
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
        val detailsPageUrl = listItem.selectFirst(DETAILS_PAGE_URL)?.attr("abs:href") ?: return null
        val name = listItem.selectFirst(TORRENT_NAME)?.text() ?: return null
        val torrentId = TorrentUtils.createTorrentId(providerId, detailsPageUrl)
        val size = listItem.selectFirst(SIZE)
            ?.ownText()
            ?.replace('o', 'B')
            ?.let(FileSizeUtils::normalizeSize)
        val seeders = listItem.selectFirst(SEEDERS)?.ownText()?.toUIntOrNull()
        val peers = listItem.selectFirst(PEERS)?.ownText()?.toUIntOrNull()
        val uploadDate = listItem.selectFirst(UPLOAD_DATE)?.ownText()?.let {
            TorrentDateParser.parse(date = it, format = "dd/MM/yyyy")
        }
        val category = listItem.selectFirst(CATEGORY)
            ?.removeClass("fa")
            ?.className()
            ?.let(::categoryFromIconName)

        return TorrentItem(
            id = torrentId,
            name = name,
            size = size,
            seeders = seeders,
            peers = peers,
            uploadDate = uploadDate,
            providerName = providerName,
            category = category,
            magnetUri = MagnetUriState.RequiresFetch(detailsPageUrl),
        )
    }

    private fun categoryFromIconName(iconName: String) =
        when (iconName) {
            "fa-desktop" -> TorrentCategory.Series
            "fa-video-camera" -> TorrentCategory.Movies
            "fa-music" -> TorrentCategory.Music
            "fa-book" -> TorrentCategory.Books
            "fa-laptop" -> TorrentCategory.Apps
            "fa-gamepad" -> TorrentCategory.Games
            else -> TorrentCategory.Other
        }

    private companion object {
        private const val LIST_ITEM = "table > tbody > tr"
        private const val TORRENT_NAME = "td:nth-child(1) > a"
        private const val SIZE = "td:nth-child(3)"
        private const val SEEDERS = "td:nth-child(4) > span.seed_ok"
        private const val PEERS = "td:nth-child(5)"
        private const val UPLOAD_DATE = "td:nth-child(2)"
        private const val CATEGORY = "td:nth-child(1) > i"
        private const val DETAILS_PAGE_URL = "td:nth-child(1) > a"
    }
}

private object Torrent9DetailsPageParser {
    private const val TORRENT_NAME = "div.movie-section h1"
    private const val SIZE = "strong:containsOwn(Poids du torrent)"
    private const val SEEDERS = """li[style="color:green"]"""
    private const val PEERS = """li[style="color:red"]"""
    private const val UPLOAD_DATE = "strong:containsOwn(Date d\\'ajout)"
    private const val CATEGORY = "strong:containsOwn(Catégories)"
    private const val MAGNET_URL = """a[href^="magnet:?"]"""
    private const val DESCRIPTION = "p.description_torrent"
    private const val POSTER_URL = "div.movie-img > img"

    suspend fun parse(html: String, pageUrl: String): TorrentDetails? =
        withContext(Dispatchers.Default) {
            val html = Jsoup.parse(html, pageUrl)

            val torrentName = html.selectFirst(TORRENT_NAME)?.ownText() ?: return@withContext null
            val magnetUri = html.selectFirst(MAGNET_URL)?.attr("href") ?: return@withContext null
            val size = html.selectFirst(SIZE)
                ?.parent()
                ?.nextElementSibling()
                ?.nextElementSibling()
                ?.ownText()
                ?.dropLast(1)
                ?.let { "${it}B" }
                ?.let(FileSizeUtils::normalizeSize)
            val seeders = html.selectFirst(SEEDERS)?.ownText()?.toUIntOrNull()
            val peers = html.selectFirst(PEERS)?.ownText()?.toUIntOrNull()
            val uploadDate = html.selectFirst(UPLOAD_DATE)
                ?.parent()
                ?.nextElementSibling()
                ?.nextElementSibling()
                ?.ownText()
                ?.let { TorrentDateParser.parse(date = it, format = "dd/MM/yyyy") }
            val category = html.selectFirst(CATEGORY)
                ?.parent()
                ?.nextElementSibling()
                ?.nextElementSibling()
                ?.selectFirst("a")
                ?.attr("href")
                ?.removePrefix("/torrents_")
                ?.removeSuffix(".html")
                ?.let(::getCategoryFromRaw)
            val description = html.selectFirst(DESCRIPTION)?.html()
            val posterUrl = html.selectFirst(POSTER_URL)?.attr("abs:src")

            TorrentDetails(
                infoHash = TorrentUtils.getInfoHashFromMagnetUri(magnetUri),
                magnetUri = magnetUri,
                name = torrentName,
                size = size,
                seeders = seeders,
                peers = peers,
                uploadDate = uploadDate,
                category = category,
                description = description,
                posterUrl = posterUrl,
            )
        }

    private fun getCategoryFromRaw(raw: String) = when (raw) {
        "ebook" -> TorrentCategory.Books
        "films" -> TorrentCategory.Movies
        "jeux-consoles" -> TorrentCategory.Games
        "jeux-pc" -> TorrentCategory.Games
        "logiciels" -> TorrentCategory.Apps
        "musique" -> TorrentCategory.Music
        "series" -> TorrentCategory.Series
        else -> TorrentCategory.Other
    }

    suspend fun extractMagnetUri(detailsPageHtml: String): String? =
        withContext(Dispatchers.Default) {
            Jsoup.parse(detailsPageHtml).selectFirst(MAGNET_URL)?.attr("href")
        }
}