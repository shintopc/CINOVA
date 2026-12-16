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

class TorrentDownloads(private val networkClient: TorrentHubHttpClient) :
    SearchProvider,
    LatestTorrentsProvider,
    TopTorrentsProvider,
    MagnetUriProvider,
    TorrentDetailsProvider {
    override val id = "torrentdownloads"
    override val name = "TorrentDownloads"
    override val url = "https://torrentdownloads.pro"
    override val cloudflareSolverUrl = "$url/search/?s_cat=0&search=ubuntu"
    override val safety = SearchProviderSafety.Safe
    override val supportedCategories = setOf(
        TorrentCategory.Anime,
        TorrentCategory.Apps,
        TorrentCategory.Books,
        TorrentCategory.Games,
        TorrentCategory.Movies,
        TorrentCategory.Music,
        TorrentCategory.Series,
        TorrentCategory.Other,
    )
    override val isCloudflareProtected = true
    override val enabledByDefault = true

    private val resultsPageParser = TorrentDownloadsResultsPageParser(id, name)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/search")

            val categoryId = getCategoryId(category = category)
            append("/?s_cat=$categoryId")
            append("&search=$query")
        }
        val responseHtml = networkClient.getText(url = requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    private fun getCategoryId(category: TorrentCategory) = when (category) {
        TorrentCategory.All -> 0
        TorrentCategory.Anime -> 1
        TorrentCategory.Apps -> 7
        TorrentCategory.Books -> 2
        TorrentCategory.Games -> 3
        TorrentCategory.Movies -> 4
        TorrentCategory.Music -> 5
        TorrentCategory.Series -> 8
        TorrentCategory.Porn, TorrentCategory.Other -> 9
    }

    override suspend fun getLatestTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = when (category) {
            TorrentCategory.Anime -> "$url/view/today/Anime.html"
            TorrentCategory.Apps -> "$url/view/today/Software.html"
            TorrentCategory.Books -> "$url/view/today/Books.html"
            TorrentCategory.Games -> "$url/view/today/Games.html"
            TorrentCategory.Movies -> "$url/view/today/Movies.html"
            TorrentCategory.Music -> "$url/view/today/Music.html"
            TorrentCategory.Series -> "$url/view/today/TV_Shows.html"
            TorrentCategory.Other -> "$url/view/today/Other.html"
            else -> "$url/most-active"
        }
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getTopTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = when (category) {
            TorrentCategory.Anime -> "$url/view/popular/Anime.html"
            TorrentCategory.Apps -> "$url/view/popular/Software.html"
            TorrentCategory.Books -> "$url/view/popular/Books.html"
            TorrentCategory.Games -> "$url/view/popular/Games.html"
            TorrentCategory.Movies -> "$url/view/popular/Movies.html"
            TorrentCategory.Music -> "$url/view/popular/Music.html"
            TorrentCategory.Series -> "$url/view/popular/TV_Shows.html"
            TorrentCategory.Other -> "$url/view/popular/Other.html"
            else -> "$url/most-seeded"
        }
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getMagnetUri(url: String): String {
        val detailsPageHtml = networkClient.getText(url)
        return TorrentDownloadsDetailsPageParser.extractMagnetUri(detailsPageHtml)
            ?: error("Failed to retrieve magnet URI from '$url'")
    }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val responseHtml = networkClient.getText(detailsPageUrl)
        return TorrentDownloadsDetailsPageParser.parse(
            html = responseHtml,
            pageUrl = detailsPageUrl,
        )
    }
}

private class TorrentDownloadsResultsPageParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
) {
    private companion object {
        private const val LIST_ITEM_CONTAINER = "div.inner_container"
        private const val LIST_ITEM = "div.grey_bar3"
        private const val TORRENT_NAME = "p:nth-child(1) > a:nth-child(2)"
        private const val SIZE = "span:nth-child(5)"
        private const val SEEDERS = "span:nth-child(4)"
        private const val PEERS = "span:nth-child(3)"
        private const val CATEGORY = "p:nth-child(1) > img:nth-child(1)"
        private const val DETAILS_PAGE_URL = TORRENT_NAME
    }

    suspend fun parse(html: String, pageUrl: String): List<TorrentItem> =
        withContext(Dispatchers.Default.limitedParallelism(3)) {
            Jsoup.parse(html, pageUrl)
                .select(LIST_ITEM_CONTAINER)
                .last()
                ?.select(LIST_ITEM)
                ?.drop(2)
                ?.mapNotNull(::parseListItem)
                .orEmpty()
        }

    private fun parseListItem(listItem: Element): TorrentItem? {
        val detailsPageUrl = listItem.selectFirst(DETAILS_PAGE_URL)
            ?.attr("abs:href")
            ?: return null
        val name = listItem.selectFirst(TORRENT_NAME)
            ?.ownText()
            ?: return null

        val torrentId = TorrentUtils.createTorrentId(providerId, detailsPageUrl)
        val size = listItem.selectFirst(SIZE)?.ownText()
        val seeders = listItem.selectFirst(SEEDERS)?.ownText()?.toUIntOrNull()
        val peers = listItem.selectFirst(PEERS)?.ownText()?.toUIntOrNull()
        val category = listItem.selectFirst(CATEGORY)
            ?.attr("src")
            ?.let(::getCategoryFromCategoryIconUrl)

        return TorrentItem(
            id = torrentId,
            name = name,
            size = size,
            seeders = seeders,
            peers = peers,
            providerName = providerName,
            category = category,
            magnetUri = MagnetUriState.RequiresFetch(detailsPageUrl),
            detailsPageUrl = detailsPageUrl,
        )
    }
}

private object TorrentDownloadsDetailsPageParser {
    private const val TORRENT_NAME = "div.inner_container > h1.titl_1 > span"
    private const val SIZE = "div.inner_container > div:nth-child(13) > p"
    private const val SEEDERS = "div.inner_container > div:nth-child(15) > p"
    private const val PEERS = "div.inner_container > div:nth-child(16) > p"
    private const val UPLOAD_DATE = "div.inner_container > div:nth-child(19) > p"
    private const val CATEGORY = "div.inner_container > h1:nth-child(1) > img"
    private const val LAST_CHECKED = "div.inner_container > div:nth-child(18) > p"
    private const val MAGNET_URI = """a[href^="magnet:?"]"""
    private const val FILE_DOWNLOAD_LINK = "u.download > li:nth-child(2) > a"
    private const val DATE_FORMAT = "uuuu-MM-dd HH:mm:ss"

    suspend fun parse(html: String, pageUrl: String): TorrentDetails? =
        withContext(Dispatchers.Default) {
            val html = Jsoup.parse(html, pageUrl)

            val torrentName = html.selectFirst(TORRENT_NAME)?.ownText() ?: return@withContext null
            val magnetUri = html.selectFirst(MAGNET_URI)?.attr("href") ?: return@withContext null
            val size = html.selectFirst(SIZE)?.ownText()
            val seeders = html.selectFirst(SEEDERS)?.ownText()?.toUIntOrNull()
            val peers = html.selectFirst(PEERS)?.ownText()?.toUIntOrNull()
            val uploadDate = html.selectFirst(UPLOAD_DATE)
                ?.ownText()
                ?.trim()
                ?.runCatching { TorrentDateParser.parse(date = this, format = DATE_FORMAT) }
                ?.getOrNull()
            val category = html.selectFirst(CATEGORY)
                ?.attr("src")
                ?.let(::getCategoryFromCategoryIconUrl)
            val lastChecked = html.selectFirst(LAST_CHECKED)
                ?.ownText()
                ?.removeSuffix(" ()")
                ?.trim()
                ?.runCatching { TorrentDateParser.parse(date = this, format = DATE_FORMAT) }
                ?.getOrNull()
            val fileDownloadLink = html.selectFirst(FILE_DOWNLOAD_LINK)?.attr("abs:href")

            TorrentDetails(
                infoHash = TorrentUtils.getInfoHashFromMagnetUri(magnetUri),
                name = torrentName,
                size = size,
                seeders = seeders,
                peers = peers,
                uploadDate = uploadDate,
                category = category,
                lastChecked = lastChecked,
                magnetUri = magnetUri,
                fileDownloadLink = fileDownloadLink
            )
        }

    suspend fun extractMagnetUri(detailsPageHtml: String): String? =
        withContext(Dispatchers.Default) {
            Jsoup.parse(detailsPageHtml).selectFirst(MAGNET_URI)?.attr("href")
        }
}

private fun getCategoryFromCategoryIconUrl(url: String): TorrentCategory =
    when (url.removePrefix("/templates/new/images/icons/")) {
        "menu_icon0.png" -> TorrentCategory.All
        "menu_icon1.png" -> TorrentCategory.Anime
        "menu_icon2.png" -> TorrentCategory.Books
        "menu_icon3.png" -> TorrentCategory.Games
        "menu_icon4.png" -> TorrentCategory.Movies
        "menu_icon5.png" -> TorrentCategory.Music
        "menu_icon7.png" -> TorrentCategory.Apps
        "menu_icon8.png" -> TorrentCategory.Series
        "menu_icon9.png" -> TorrentCategory.Other
        else -> TorrentCategory.Other
    }