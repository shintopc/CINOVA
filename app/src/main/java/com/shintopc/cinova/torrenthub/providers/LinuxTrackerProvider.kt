/*
 * Adapted from TorrentSearch (https://github.com/prajwalch/TorrentSearch)
 * Copyright (c) 2026 Prajwal Chapagain
 * Licensed under the MIT License.
 */
package com.shintopc.cinova.torrenthub.providers

import com.shintopc.cinova.torrenthub.model.MagnetUriState
import com.shintopc.cinova.torrenthub.model.SearchProviderId
import com.shintopc.cinova.torrenthub.model.SearchProviderSafety
import com.shintopc.cinova.torrenthub.model.TorrentCategory
import com.shintopc.cinova.torrenthub.model.TorrentDetails
import com.shintopc.cinova.torrenthub.model.TorrentItem
import com.shintopc.cinova.torrenthub.network.TorrentHubHttpClient
import com.shintopc.cinova.torrenthub.util.TorrentDateParser
import com.shintopc.cinova.torrenthub.util.TorrentUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * Open-source Linux distribution torrents via LinuxTracker.
 */
class LinuxTrackerProvider(
    private val httpClient: TorrentHubHttpClient,
) : SearchProvider, LatestTorrentsProvider, TopTorrentsProvider, MagnetUriProvider, TorrentDetailsProvider {
    override val id = "linuxtracker"
    override val name = "LinuxTracker"
    override val url = "https://linuxtracker.org"
    override val supportedCategories = setOf(TorrentCategory.Apps)
    override val safety = SearchProviderSafety.Safe
    override val enabledByDefault = true

    private val resultsPageParser = LinuxTrackerResultsPageParser(id, name)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> {
        val requestUrl = "$url/index.php?page=torrents&search=$query&category=0&active=0"
        val responseHtml = httpClient.getText(requestUrl)
        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val responseHtml = httpClient.getText(detailsPageUrl)
        return LinuxTrackerDetailsPageParser.parse(html = responseHtml, pageUrl = detailsPageUrl, providerName = name)
    }

    override suspend fun getLatestTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = "$url/torrents/"
        val responseHtml = httpClient.getText(requestUrl)
        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getTopTorrents(category: TorrentCategory): List<TorrentItem> =
        getLatestTorrents(category)

    override suspend fun getMagnetUri(url: String): String {
        val detailsPageHtml = httpClient.getText(url)
        return LinuxTrackerDetailsPageParser.extractMagnetUri(detailsPageHtml)
            ?: error("Failed to retrieve magnet URI from '$url'")
    }
}

private class LinuxTrackerResultsPageParser(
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
        val torrentName = listItem.selectFirst(TORRENT_NAME)?.ownText()?.takeIf { it.isNotBlank() } ?: return null
        val detailsPageUrl = listItem.selectFirst(DETAILS_PAGE_URL)
            ?.attr("abs:href")
            ?.takeIf { it.isNotBlank() }
            ?: return null

        val remoteId = detailsPageUrl.removeSuffix("/").takeLastWhile { it != '/' }
        val torrentId = TorrentUtils.createTorrentId(providerId, remoteId)
        val size = listItem.selectFirst(SIZE)?.ownText()?.takeIf { it.isNotBlank() }
        val seeders = listItem.selectFirst(SEEDERS)?.ownText()?.toUIntOrNull()
        val peers = listItem.selectFirst(PEERS)?.ownText()?.toUIntOrNull()
        val uploadDate = listItem.selectFirst(UPLOAD_DATE)
            ?.ownText()
            ?.trim()
            ?.let { TorrentDateParser.parse(date = it, format = "MMM d, yyyy") }

        return TorrentItem(
            id = torrentId,
            name = torrentName,
            size = size,
            seeders = seeders,
            peers = peers,
            uploadDate = uploadDate,
            category = TorrentCategory.Apps,
            providerId = providerId,
            providerName = providerName,
            magnetUri = MagnetUriState.RequiresFetch(detailsPageUrl),
            detailsPageUrl = detailsPageUrl,
        )
    }

    private companion object {
        private const val LIST_ITEM = "table.torrent-table > tbody > tr"
        private const val TORRENT_NAME = "td.torrent-name-cell > a.torrent-name"
        private const val SIZE = "td:nth-child(4)"
        private const val SEEDERS = "td.seeds > strong"
        private const val PEERS = "td.leeches > strong"
        private const val UPLOAD_DATE = "td:nth-child(3)"
        private const val DETAILS_PAGE_URL = TORRENT_NAME
    }
}

private object LinuxTrackerDetailsPageParser {
    private const val TORRENT_NAME = "div.detail-title-block > h2"
    private const val SIZE = "dl.torrent-meta > div:nth-child(3) > dd"
    private const val SEEDERS = "div.detail-stats strong.seeds"
    private const val PEERS = "div.detail-stats strong.leeches"
    private const val UPLOAD_DATE = "dl.torrent-meta > div:nth-child(2) > dd"
    private const val DESCRIPTION = "div.torrent-description"
    private const val MAGNET_URI = """a[href^="magnet:?"]"""
    private const val FILE_DOWNLOAD_LINK = "a.torrent-action.primary-action"
    private const val SCREENSHOT = "div.torrent-screenshot-grid img"

    suspend fun parse(html: String, pageUrl: String, providerName: String): TorrentDetails? =
        withContext(Dispatchers.Default) {
            val dom = Jsoup.parse(html, pageUrl)
            val torrentName = dom.selectFirst(TORRENT_NAME)?.ownText() ?: return@withContext null
            val magnetUri = dom.selectFirst(MAGNET_URI)?.attr("href")
            val size = dom.selectFirst(SIZE)?.ownText()
            val seeders = dom.selectFirst(SEEDERS)?.ownText()?.toUIntOrNull()
            val peers = dom.selectFirst(PEERS)?.ownText()?.toUIntOrNull()
            val uploadDate = dom.selectFirst(UPLOAD_DATE)
                ?.ownText()
                ?.let { TorrentDateParser.parse(date = it, format = "MMM d, yyyy HH:mm") }
            val description = dom.selectFirst(DESCRIPTION)?.text()
            val fileDownloadLink = dom.selectFirst(FILE_DOWNLOAD_LINK)?.attr("abs:href")
            val screenshotUrls = dom.select(SCREENSHOT).map { it.attr("abs:src") }.filter { it.isNotBlank() }

            TorrentDetails(
                name = torrentName,
                magnetUri = magnetUri,
                size = size,
                seeders = seeders,
                peers = peers,
                uploadDate = uploadDate,
                category = TorrentCategory.Apps,
                fileDownloadLink = fileDownloadLink,
                description = description,
                screenshotUrls = screenshotUrls,
                providerName = providerName,
                detailsPageUrl = pageUrl,
            )
        }

    suspend fun extractMagnetUri(detailsPageHtml: String): String? =
        withContext(Dispatchers.Default) {
            Jsoup.parse(detailsPageHtml).selectFirst(MAGNET_URI)?.attr("href")
        }
}
