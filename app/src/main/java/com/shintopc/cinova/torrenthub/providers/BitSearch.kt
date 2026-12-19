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
import com.shintopc.cinova.torrenthub.providers.SearchProvider
import com.shintopc.cinova.torrenthub.model.SearchProviderId
import com.shintopc.cinova.torrenthub.providers.TopTorrentsProvider
import com.shintopc.cinova.torrenthub.providers.TorrentDetailsProvider
import com.shintopc.cinova.torrenthub.util.TorrentDateParser
import com.shintopc.cinova.torrenthub.util.TorrentUtils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

import java.time.format.DateTimeParseException

class BitSearch(private val networkClient: TorrentHubHttpClient) :
    SearchProvider,
    TorrentDetailsProvider,
    LatestTorrentsProvider,
    TopTorrentsProvider {
    override val id = "bitsearch"
    override val name = "BitSearch"
    override val url = "https://bitsearch.to"
    override val supportedCategories: Set<TorrentCategory> = setOf(
        TorrentCategory.Anime,
        TorrentCategory.Apps,
        TorrentCategory.Books,
        TorrentCategory.Games,
        TorrentCategory.Movies,
        TorrentCategory.Music,
        TorrentCategory.Porn,
        TorrentCategory.Series,
        TorrentCategory.Other,
    )
    override val safety = SearchProviderSafety.Safe
    override val enabledByDefault = false

    private val resultsPageParser = BitSearchResultsPageParser(id, name)

    override suspend fun search(query: String, category: TorrentCategory): List<TorrentItem> =
        coroutineScope {
            val categoryId = getCategoryId(category = category)
            val searches = (1..5).map { page ->
                async(Dispatchers.IO) {
                    search(query = query, categoryId = categoryId, page = page)
                }
            }

            searches.awaitAll().flatten()
        }

    private suspend fun search(query: String, categoryId: Int?, page: Int): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/search")
            append("?q=$query")
            append("&page=$page")
            append("&sortBy=seeders")

            // Weird way to handle 'TorrentCategory.All'
            if (categoryId != null) {
                append("&category=$categoryId")
            }
        }

        val responseHtml = networkClient.getText(requestUrl)
        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    private fun getCategoryId(category: TorrentCategory): Int? = when (category) {
        TorrentCategory.All -> null
        TorrentCategory.Anime -> 4
        TorrentCategory.Apps -> 5
        TorrentCategory.Books -> 9
        TorrentCategory.Games -> 6
        TorrentCategory.Movies -> 2
        TorrentCategory.Music -> 7
        TorrentCategory.Porn -> 10
        TorrentCategory.Series -> 3
        TorrentCategory.Other -> 1
    }

    override suspend fun getDetails(detailsPageUrl: String): TorrentDetails? {
        val responseHtml = networkClient.getText(detailsPageUrl)
        return BitSearchDetailsPageParser.parse(html = responseHtml, pageUrl = detailsPageUrl)
    }

    override suspend fun getLatestTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/latest")
            getCategoryId(category)?.let { append("?category=$it") }
        }
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }

    override suspend fun getTopTorrents(category: TorrentCategory): List<TorrentItem> {
        val requestUrl = buildString {
            append(url)
            append("/trending")
            getCategoryId(category)?.let { append("?category=$it") }
        }
        val responseHtml = networkClient.getText(requestUrl)

        return resultsPageParser.parse(html = responseHtml, pageUrl = requestUrl)
    }
}

private class BitSearchResultsPageParser(
    private val providerId: SearchProviderId,
    private val providerName: String,
) {
    suspend fun parse(html: String, pageUrl: String): List<TorrentItem> =
        withContext(Dispatchers.Default) {
            Jsoup
                .parse(html, pageUrl)
                .select(LIST_ITEM)
                .mapNotNull { parseListItem(it) }
        }

    private fun parseListItem(listItem: Element): TorrentItem? {
        val nameElement = listItem.selectFirst(TORRENT_NAME) ?: return null
        val name = nameElement.text()
        val magnetUri = listItem.selectFirst(MAGNET_LINK)?.attr("href") ?: return null

        val torrentRemoteId = nameElement.attr("href")
            .takeLastWhile { it != '/' }
            .takeIf { it.isNotBlank() }
        val torrentId = TorrentUtils.createTorrentId(
            providerId = providerId,
            sourceId = torrentRemoteId ?: TorrentUtils.getInfoHashFromMagnetUri(magnetUri),
        )

        val size = listItem.selectFirst(SIZE)?.ownText()
        val seeders = listItem.selectFirst(SEEDERS)?.ownText()
        val peers = listItem.selectFirst(PEERS)?.ownText()
        val uploadDate = listItem.selectFirst(UPLOAD_DATE)?.ownText()?.let {
            try {
                TorrentDateParser.parse(date = it, format = "M/d/yyyy")
            } catch (_: DateTimeParseException) {
                TorrentDateParser.tryParseRelative(it)
            }
        }
        val category = listItem.selectFirst(CATEGORY)?.ownText()?.let(::categoryFromRawString)
        val fileDownloadLink = listItem.selectFirst(FILE_DOWNLOAD_LINK)?.attr("abs:href")
        val detailsPageUrl = listItem.selectFirst(DETAILS_PAGE_URL)?.attr("abs:href")

        return TorrentItem(
            id = torrentId,
            name = name,
            size = size,
            seeders = seeders?.toUIntOrNull(),
            peers = peers?.toUIntOrNull(),
            providerName = providerName,
            uploadDate = uploadDate,
            category = category,
            magnetUri = MagnetUriState.Available(magnetUri),
            fileDownloadLink = fileDownloadLink,
            detailsPageUrl = detailsPageUrl,
        )
    }

    private companion object {
        private const val LIST_ITEM = "div.space-y-4 > div > div:nth-child(1)"
        private const val TORRENT_INFO = "> div:nth-child(1)"
        private const val DOWNLOAD_LINKS = "> div:nth-child(2)"
        private const val CATEGORY_AND_METADATA = "$TORRENT_INFO > div:nth-last-child(2)"
        private const val SWARM_STATS = "$TORRENT_INFO > div:nth-last-child(1)"
        private const val TORRENT_NAME = "$TORRENT_INFO h3"
        private const val SIZE = "$CATEGORY_AND_METADATA > span:nth-child(2) > span"
        private const val SEEDERS = "$SWARM_STATS > span:nth-child(1) > span:nth-child(2)"
        private const val PEERS = "$SWARM_STATS > span:nth-child(2) > span:nth-child(2)"
        private const val UPLOAD_DATE = "$CATEGORY_AND_METADATA > span:nth-child(3) > span"
        private const val CATEGORY = "$CATEGORY_AND_METADATA > span:nth-child(1) > span"
        private const val MAGNET_LINK = "$DOWNLOAD_LINKS > a:nth-child(2)"
        private const val FILE_DOWNLOAD_LINK = "$DOWNLOAD_LINKS > a:nth-child(1)"
        private const val DETAILS_PAGE_URL = "$TORRENT_NAME > a"
    }
}

private object BitSearchDetailsPageParser {
    private const val NAME =
        "body > div > main > div > main > div > div.lg\\:col-span-2.space-y-4.sm\\:space-y-6.lg\\:space-y-8 > div.bg-white.rounded-xl.shadow-lg.border.border-gray-200.overflow-hidden > div.bg-gradient-to-r.from-blue-600.to-purple-600.p-3.sm\\:p-4.text-white > div > div.flex.flex-col.sm\\:flex-row.gap-3.sm\\:gap-4 > div.flex-1.min-w-0.text-center.sm\\:text-left > h1"
    private const val SIZE =
        "body > div > main > div > main > div > div.lg\\:col-span-2.space-y-4.sm\\:space-y-6.lg\\:space-y-8 > div.bg-white.rounded-xl.shadow-lg.border.border-gray-200.overflow-hidden > div.bg-gradient-to-r.from-blue-600.to-purple-600.p-3.sm\\:p-4.text-white > div > div.grid.grid-cols-2.sm\\:grid-cols-4.gap-2.sm\\:gap-3 > div:nth-child(3) > div.text-lg.sm\\:text-xl.font-bold.text-white"
    private const val SEEDERS =
        "body > div > main > div > main > div > div.lg\\:col-span-2.space-y-4.sm\\:space-y-6.lg\\:space-y-8 > div.bg-white.rounded-xl.shadow-lg.border.border-gray-200.overflow-hidden > div.bg-gradient-to-r.from-blue-600.to-purple-600.p-3.sm\\:p-4.text-white > div > div.grid.grid-cols-2.sm\\:grid-cols-4.gap-2.sm\\:gap-3 > div:nth-child(1) > div.text-lg.sm\\:text-xl.font-bold.text-white"
    private const val PEERS =
        "body > div > main > div > main > div > div.lg\\:col-span-2.space-y-4.sm\\:space-y-6.lg\\:space-y-8 > div.bg-white.rounded-xl.shadow-lg.border.border-gray-200.overflow-hidden > div.bg-gradient-to-r.from-blue-600.to-purple-600.p-3.sm\\:p-4.text-white > div > div.grid.grid-cols-2.sm\\:grid-cols-4.gap-2.sm\\:gap-3 > div:nth-child(2) > div.text-lg.sm\\:text-xl.font-bold.text-white"
    private const val UPLOAD_DATE =
        "body > div > main > div > main > div > div.lg\\:col-span-2.space-y-4.sm\\:space-y-6.lg\\:space-y-8 > div.flex.flex-col.gap-6 > div:nth-child(1) > div.p-6 > div.grid.grid-cols-1.md\\:grid-cols-2.gap-8 > div.space-y-4 > div > div:nth-child(1) > div.text-sm.font-bold.text-gray-900"
    private const val LAST_CHECKED =
        "body > div > main > div > main > div > div.lg\\:col-span-2.space-y-4.sm\\:space-y-6.lg\\:space-y-8 > div.flex.flex-col.gap-6 > div:nth-child(1) > div.p-6 > div.grid.grid-cols-1.md\\:grid-cols-2.gap-8 > div.space-y-4 > div > div:nth-child(2) > div.text-sm.font-bold.text-gray-900"
    private const val CATEGORY =
        "body > div > main > div > main > div > div.lg\\:col-span-2.space-y-4.sm\\:space-y-6.lg\\:space-y-8 > div.bg-white.rounded-xl.shadow-lg.border.border-gray-200.overflow-hidden > div.bg-gradient-to-r.from-blue-600.to-purple-600.p-3.sm\\:p-4.text-white > div > div.flex.flex-col.sm\\:flex-row.gap-3.sm\\:gap-4 > div.flex-1.min-w-0.text-center.sm\\:text-left > div.flex.flex-wrap.justify-center.sm\\:justify-start.gap-1\\.5.sm\\:gap-2.mb-2.sm\\:mb-3 > span.inline-flex.items-center.px-2.sm\\:px-3.py-1.rounded-full.text-xs.font-semibold.bg-white.bg-opacity-20.text-white.backdrop-blur-sm"
    private const val MAGNET_URI = """a[href^="magnet:?"]"""
    private const val FILE_DOWNLOAD_LINK = """a[href^="/download/torrent/"]"""
    private const val DATE_FORMAT = "M/d/yyyy"

    suspend fun parse(html: String, pageUrl: String): TorrentDetails? =
        withContext(Dispatchers.Default) {
            val html = Jsoup.parse(html, pageUrl)

            val name = html.selectFirst(NAME)?.ownText() ?: return@withContext null
            val magnetUri = html.selectFirst(MAGNET_URI)?.attr("href") ?: return@withContext null
            val infoHash = TorrentUtils.getInfoHashFromMagnetUri(magnetUri)
            val size = html.selectFirst(SIZE)?.ownText()
            val seeders = html.selectFirst(SEEDERS)?.ownText()?.toUIntOrNull()
            val peers = html.selectFirst(PEERS)?.ownText()?.toUIntOrNull()
            val uploadDate = html.selectFirst(UPLOAD_DATE)?.ownText()
                ?.let { TorrentDateParser.parse(date = it, format = DATE_FORMAT) }
            val lastChecked = html.selectFirst(LAST_CHECKED)?.ownText()
                ?.let { TorrentDateParser.parse(date = it, format = DATE_FORMAT) }
            val category = html.selectFirst(CATEGORY)?.ownText()?.let(::categoryFromRawString)
            val fileDownloadLink = html.selectFirst(FILE_DOWNLOAD_LINK)?.attr("abs:href")

            TorrentDetails(
                infoHash = infoHash,
                name = name,
                size = size,
                seeders = seeders,
                peers = peers,
                uploadDate = uploadDate,
                category = category,
                lastChecked = lastChecked,
                magnetUri = magnetUri,
                fileDownloadLink = fileDownloadLink,
            )
        }
}

private fun categoryFromRawString(raw: String): TorrentCategory = when (raw) {
    "Other",
    "Other/Audio",
    "Other/Video",
    "Other/Image",
    "Other/Document",
    "Other/Program",
    "Other/Android",
    "Other/DiskImage",
    "Other/Source Code",
    "Other/Database",
    "Other/Archive",
        -> TorrentCategory.Other

    "Movies",
    "Movies/Dub/Dual Audio",
        -> TorrentCategory.Movies

    "TV" -> TorrentCategory.Series

    "Anime",
    "Anime/Dub/Dual Audio",
    "Anime/Subbed",
    "Anime/Raw",
        -> TorrentCategory.Anime

    "Softwares",
    "Softwares/Windows",
    "Softwares/Mac",
    "Softwares/Android",
        -> TorrentCategory.Apps

    "Games",
    "Games/PC",
    "Games/Mac",
    "Games/Linux",
    "Games/Android",
        -> TorrentCategory.Games

    "Music",
    "Music/mp3",
    "Music/Lossless",
    "Music/Album",
    "Music/Video",
        -> TorrentCategory.Music

    "AudioBook",
    "Ebook/Course",
        -> TorrentCategory.Books

    "XXX" -> TorrentCategory.Porn

    else -> TorrentCategory.Other
}