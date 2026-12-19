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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

class MegaPeer(private val networkClient: TorrentHubHttpClient) :
    SearchProvider,
    MagnetUriProvider,
    LatestTorrentsProvider,
    TopTorrentsProvider,
    TorrentDetailsProvider {
    override val id = "megapeer"
    override val name = "MegaPeer"
    override val url = "https://megapeer.vip"
    override val supportedCategories = setOf(
        TorrentCategory.Apps,
        TorrentCategory.Books,
        TorrentCategory.Games,
        TorrentCategory.Movies,
        TorrentCategory.Music,
        TorrentCategory.Other,
        TorrentCategory.Series,
    )
    override val safety = SearchProviderSafety.Safe
    override val enabledByDefault = false

    private val categoryMap = mapOf(
        TorrentCategory.All to 0,
        TorrentCategory.Apps to 29,
        TorrentCategory.Books to 52,
        TorrentCategory.Games to 28,
        TorrentCategory.Movies to 80,
        TorrentCategory.Music to 94,
        TorrentCategory.Other to 59,
        TorrentCategory.Series to 6,
    )
    private val resultsPageParser = MegaPeerResultsPageParser(id, name)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val categoryId = categoryMap[category] ?: 0
        val requestUrl =
            "$url/browse.php?search=$query&age=&cat=$categoryId&stype=0&sort=0&ascdesc=0"
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val responseHtml = networkClient.getText(detailsPageUrl)
        return MegaPeersDetailsPageParser.parse(html = responseHtml, pageUrl = detailsPageUrl)
    }

    override suspend fun getMagnetUri(url: String): String {
        val detailsPageHtml = networkClient.getText(url)
        return MegaPeersDetailsPageParser.extractMagnetUri(detailsPageHtml)
            ?: error("Failed to retrieve magnet URI from '$url'")
    }

    override suspend fun getLatestTorrents(category: TorrentCategory): List<TorrentItem> {
        val responseHtml = networkClient.getText(url)
        return resultsPageParser.parse(responseHtml, url)
    }

    override suspend fun getTopTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = "$url/top"
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(responseHtml, requestUrl)
    }
}

private class MegaPeerResultsPageParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
) {
    private companion object {
        private const val LIST_ITEM = "div#index > table > tbody > tr.table_fon"
        private const val TORRENT_NAME = "td:nth-child(2) > a:nth-child(2)"
        private const val SIZE = "td:nth-child(3)"
        private const val SEEDERS = "td:nth-child(4) > font:nth-child(2)"
        private const val PEERS = "td:nth-child(4) > font:nth-child(4)"
        private const val FILE_DOWNLOAD_LINK = "td:nth-child(2) > a:nth-child(1)"
        private const val DETAILS_PAGE_URL = TORRENT_NAME
        private const val UPLOAD_DATE = "td:nth-child(1)"
    }

    suspend fun parse(html: String, pageUrl: String): List<TorrentItem> =
        withContext(Dispatchers.Default) {
            Jsoup.parse(html, pageUrl)
                .select(LIST_ITEM)
                .map { async { parseListItem(it) } }
                .awaitAll()
                .filterNotNull()
        }

    private fun parseListItem(listItem: Element): TorrentItem? {
        val detailsPageUrl = listItem.selectFirst(DETAILS_PAGE_URL)?.attr("abs:href") ?: return null
        val torrentId = TorrentUtils.createTorrentId(
            providerId = providerId,
            sourceId = detailsPageUrl,
        )
        val torrentName = listItem.selectFirst(TORRENT_NAME)?.ownText() ?: return null
        val size = listItem.selectFirst(SIZE)?.ownText()
        val seeders = listItem.selectFirst(SEEDERS)?.ownText()?.toUIntOrNull()
        val peers = listItem.selectFirst(PEERS)?.ownText()?.toUIntOrNull()
        val uploadDate = listItem.selectFirst(UPLOAD_DATE)
            ?.ownText()
            ?.replace("Мая", "Май")
            ?.let { runCatching { TorrentDateParser.convertRussianMonthToEnglish(it) } }
            ?.getOrNull()
            ?.let { TorrentDateParser.parse(date = it, format = "d MMM yy") }
        val fileDownloadLink = listItem.selectFirst(FILE_DOWNLOAD_LINK)?.attr("abs:href")

        return TorrentItem(
            id = torrentId,
            name = torrentName,
            size = size,
            seeders = seeders,
            peers = peers,
            uploadDate = uploadDate,
            providerName = providerName,
            magnetUri = MagnetUriState.RequiresFetch(detailsPageUrl),
            fileDownloadLink = fileDownloadLink,
            detailsPageUrl = detailsPageUrl,
        )
    }
}

private object MegaPeersDetailsPageParser {
    private const val TORRENT_NAME = "h1"
    private const val SIZE = "td:containsOwn(Размер)"
    private const val SEEDERS = "td:containsOwn(Раздают)"
    private const val PEERS = "td:containsOwn(Качают)"
    private const val CATEGORY = "td:containsOwn(Категория)"
    private const val MAGNET_URI = """a[href^="magnet:?xt="]"""
    private const val FILE_DOWNLOAD_LINK = """a[href^="/download/"]"""
    private const val DESCRIPTION = "table#details > tbody > tr:nth-child(1) > td:nth-child(2)"
    private const val POSTER_URL = "table#details > tbody > tr:nth-child(1) > td:nth-child(2) > img"
    //    private const val UPLOAD_DATE = "td:containsOwn(Добавлен)"
    //    private const val LAST_CHECKED = "td:containsOwn(Сид был)"

    suspend fun parse(html: String, pageUrl: String): TorrentDetails? =
        withContext(Dispatchers.Default) {
            val html = Jsoup.parse(html, pageUrl)

            val torrentName = html.selectFirst(TORRENT_NAME)?.text() ?: return@withContext null
            val magnetUri = html.selectFirst(MAGNET_URI)?.attr("href") ?: return@withContext null
            val size = html.selectFirst(SIZE)
                ?.nextElementSibling()
                ?.ownText()?.takeWhile { it != '(' }?.trim()
            val seeders = html.selectFirst(SEEDERS)
                ?.nextElementSibling()
                ?.ownText()
                ?.toUIntOrNull()
            val peers = html.selectFirst(PEERS)
                ?.nextElementSibling()
                ?.ownText()
                ?.toUIntOrNull()
            val category = html.selectFirst(CATEGORY)
                ?.nextElementSibling()
                ?.selectFirst("a")
                ?.attr("href")
                ?.removePrefix("/cat/")
                ?.let(::getCategoryFromId)
            /*
            Date parsing doesn't work with Russian months.
            val uploadDate = html.selectFirst(UPLOAD_DATE)
                ?.nextElementSibling()
                ?.ownText()
                ?.substringBefore("в")
                ?.trim()
                ?.runCatching { TorrentDateParser.parse(date = this, format = "d MMMM yyyy") }
                ?.getOrNull()
            val lastChecked = html.selectFirst(LAST_CHECKED)
                ?.nextElementSibling()
                ?.ownText()
                ?.substringBefore("в")
                ?.trim()
                ?.runCatching { TorrentDateParser.parse(date = this, format = "d MMMM yyyy") }
                ?.getOrNull()
             */
            val fileDownloadLink = html.selectFirst(FILE_DOWNLOAD_LINK)?.attr("abs:href")
            val posterUrl = html.selectFirst(POSTER_URL)?.attr("src")
            val descriptionElement = html.selectFirst(DESCRIPTION)
            val screenshotUrls = descriptionElement?.let(::extractScreenshots)
            val description = descriptionElement
                ?.apply {
                    // Remove poster
                    selectFirst("img")?.remove()
                    // Remove screenshots and unsupported tags
                    select("div.sp-wrap").remove()
                }
                ?.html()

            TorrentDetails(
                infoHash = TorrentUtils.getInfoHashFromMagnetUri(magnetUri),
                name = torrentName,
                size = size,
                seeders = seeders,
                peers = peers,
//                uploadDate = uploadDate,
                category = category,
//                lastChecked = lastChecked,
                magnetUri = magnetUri,
                fileDownloadLink = fileDownloadLink,
                description = description,
                posterUrl = posterUrl,
                screenshotUrls = screenshotUrls.orEmpty(),
            )
        }

    private fun extractScreenshots(description: Element): List<String>? {
        return description.selectFirst("div.sp-head:containsOwn(Скриншоты)")
            ?.nextElementSibling()
            ?.select("img.lazy-screenshot")
            ?.mapNotNull { it.attr("data-src").takeIf { url -> url.isNotBlank() } }
    }

    private fun getCategoryFromId(id: String): TorrentCategory = when (id) {
        "80", "79" -> TorrentCategory.Movies
        "5", "6", "55", "21" -> TorrentCategory.Series
        "94" -> TorrentCategory.Music
        "28" -> TorrentCategory.Games
        "29" -> TorrentCategory.Apps
        "52" -> TorrentCategory.Books
        else -> TorrentCategory.Other
    }

    suspend fun extractMagnetUri(detailsPageHtml: String): String? =
        withContext(Dispatchers.Default) {
            Jsoup.parse(detailsPageHtml).selectFirst(MAGNET_URI)?.attr("href")
        }
}