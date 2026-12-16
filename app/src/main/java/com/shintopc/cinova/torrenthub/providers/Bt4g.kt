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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

class Bt4g(private val networkClient: TorrentHubHttpClient) :
    SearchProvider,
    LatestTorrentsProvider,
    TopTorrentsProvider,
    MagnetUriProvider,
    TorrentDetailsProvider {
    override val id = "bt4g"
    override val name = "BT4G"
    override val url = "https://bt4gprx.com"
    override val cloudflareSolverUrl = "$url/search?q=ubuntu"
    override val supportedCategories = setOf(
        TorrentCategory.Apps,
        TorrentCategory.Books,
        TorrentCategory.Movies,
        TorrentCategory.Music,
        TorrentCategory.Other,
    )
    override val safety = SearchProviderSafety.Safe
    override val isCloudflareProtected = true
    override val enabledByDefault = false

    private val categoryMap = mapOf(
        TorrentCategory.All to "all",
        TorrentCategory.Apps to "app",
        TorrentCategory.Books to "doc",
        TorrentCategory.Movies to "movie",
        TorrentCategory.Music to "audio",
        TorrentCategory.Other to "other",
    )
    private val resultsPageParser = Bt4gResultsPageParser(id, name)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val categoryName = categoryMap[category] ?: categoryMap[TorrentCategory.All]!!
        val requestUrl = "$url/search?q=$query&category=$categoryName&orderby=seeders&p=1"
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val responseHtml = networkClient.getText(detailsPageUrl)
        return Bt4gDetailsPageParser.parse(responseHtml)
    }

    override suspend fun getLatestTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = "$url/new"
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getTopTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = "$url/week"
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getMagnetUri(url: String): String {
        val detailsPageHtml = networkClient.getText(url)
        val infoHash = Bt4gDetailsPageParser.extractInfoHash(detailsPageHtml)
            ?: error("Failed to retrieve info hash from '$url'")

        return TorrentUtils.createMagnetUri(infoHash)
    }
}

private class Bt4gResultsPageParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
) {
    suspend fun parse(html: String, pageUrl: String): List<TorrentItem> =
        withContext(Dispatchers.Default) {
            Jsoup.parse(html, pageUrl)
                .select(LIST_ITEM)
                .map { async { parseListItem(it) } }
                .awaitAll()
                .filterNotNull()
        }

    fun parseListItem(listItem: Element): TorrentItem? {
        val detailsPageUrl = listItem.selectFirst(DETAILS_PAGE_URL)?.attr("abs:href") ?: return null

        val torrentRemoteId = detailsPageUrl.takeLastWhile { it != '/' }
        val torrentId = TorrentUtils.createTorrentId(
            providerId = providerId,
            sourceId = torrentRemoteId,
        )

        val torrentName = listItem.selectFirst(TORRENT_NAME)?.text() ?: return null
        val size = listItem.selectFirst(SIZE)?.ownText()?.let(FileSizeUtils::normalizeSize)
        val seeders = listItem.selectFirst(SEEDERS)?.ownText()?.toUIntOrNull()
        val peers = listItem.selectFirst(PEERS)?.ownText()?.toUIntOrNull()
        val uploadDate = listItem.selectFirst(UPLOAD_DATE)
            ?.ownText()
            ?.removePrefix("Creation Time: ")
            ?.trim()
            ?.let { rawDate ->
                runCatching {
                    TorrentDateParser.parse(date = rawDate, format = "yyyy-MM-dd")
                }.recoverCatching {
                    TorrentDateParser.tryParseRelative(rawDate)
                }.getOrNull()
            }
        val category = listItem.selectFirst(CATEGORY)?.ownText()?.let(::getCategoryFromRaw)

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

    private companion object {
        private const val LIST_ITEM = "div.notion-list-item"
        private const val TORRENT_NAME = "div.notion-list-item-title > a"
        private const val SIZE = "div.notion-list-item-meta > span:nth-child(5) > b"
        private const val SEEDERS = "div.notion-list-item-meta span#seeders"
        private const val PEERS = "div.notion-list-item-meta span#leechers"
        private const val UPLOAD_DATE = "div.notion-list-item-meta > span:nth-child(2)"
        private const val CATEGORY = "div.notion-list-item-meta span.notion-tag"
        private const val DETAILS_PAGE_URL = TORRENT_NAME
    }
}

private object Bt4gDetailsPageParser {
    private const val TORRENT_NAME = "h1.notion-detail-title"
    private const val SIZE = "span.notion-property-label:containsOwn(File Size)"
    private const val SEEDERS = "span#seeders"
    private const val PEERS = "span#leechers"
    private const val UPLOAD_DATE = "span.notion-property-label:containsOwn(Creation Time)"
    private const val CATEGORY = "span.notion-property-label:containsOwn(File Type)"
    private const val LAST_CHECKED = "span.notion-property-label:containsOwn(Updated)"
    private const val MAGNET_LINK_BTN = """a[href^="//downloadtorrentfile.com/hash/"]"""

    suspend fun parse(html: String): TorrentDetails? = withContext(Dispatchers.Default) {
        val html = Jsoup.parse(html)

        val infoHash = html.selectFirst(MAGNET_LINK_BTN)
            ?.attr("href")
            ?.removePrefix("//downloadtorrentfile.com/hash/")
            ?.takeWhile { it != '?' }
            ?: return@withContext null
        val torrentName = html.selectFirst(TORRENT_NAME)?.ownText() ?: return@withContext null
        val size = html.selectFirst(SIZE)
            ?.nextElementSibling()
            ?.ownText()
            ?.let(FileSizeUtils::normalizeSize)
        val seeders = html.selectFirst(SEEDERS)?.ownText()?.toUIntOrNull()
        val peers = html.selectFirst(PEERS)?.ownText()?.toUIntOrNull()
        val uploadDate = html.selectFirst(UPLOAD_DATE)
            ?.nextElementSibling()
            ?.ownText()
            ?.let { TorrentDateParser.parse(date = it, format = "yyyy-MM-dd") }
        val category = html.selectFirst(CATEGORY)
            ?.nextElementSibling()
            ?.ownText()
            ?.let(::getCategoryFromRaw)
        val lastChecked = html.selectFirst(LAST_CHECKED)
            ?.nextElementSibling()
            ?.ownText()
            ?.let {
                runCatching { TorrentDateParser.tryParseRelative(it) }.getOrNull()
            }

        TorrentDetails(
            infoHash = infoHash,
            magnetUri = TorrentUtils.createMagnetUri(infoHash),
            name = torrentName,
            size = size,
            seeders = seeders,
            peers = peers,
            uploadDate = uploadDate,
            category = category,
            lastChecked = lastChecked,
        )
    }

    suspend fun extractInfoHash(html: String): String? = withContext(Dispatchers.Default) {
        Jsoup.parse(html)
            .selectFirst(MAGNET_LINK_BTN)
            ?.attr("href")
            ?.removePrefix("//downloadtorrentfile.com/hash/")
            ?.takeWhile { it != '?' }
    }
}

private fun getCategoryFromRaw(raw: String): TorrentCategory = when (raw) {
    "Video", "Movie" -> TorrentCategory.Movies
    "Audio" -> TorrentCategory.Music
    "Doc" -> TorrentCategory.Books
    "App", "Application" -> TorrentCategory.Apps
    "Other" -> TorrentCategory.Other
    else -> TorrentCategory.Other
}